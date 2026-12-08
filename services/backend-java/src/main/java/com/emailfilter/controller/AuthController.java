package com.emailfilter.controller;

import com.emailfilter.dto.AccessRequestDto;
import com.emailfilter.dto.AccessStatusResponse;
import com.emailfilter.dto.AuthRequest;
import com.emailfilter.dto.AuthResponse;
import com.emailfilter.exception.AccountAccessException;
import com.emailfilter.model.OAuthToken;
import com.emailfilter.model.User;
import com.emailfilter.repository.OAuthTokenRepository;
import com.emailfilter.security.TokenCryptoService;
import com.emailfilter.service.AuthRateLimiter;
import com.emailfilter.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.*;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final AuthRateLimiter rateLimiter;
    private final OAuthTokenRepository oauthTokenRepository;
    private final TokenCryptoService tokenCryptoService;
    private final RestTemplate restTemplate;

    // Store de un solo uso y proceso-local: en despliegue multi-instancia haría falta
    // un store compartido o un state firmado.
    private final Map<String, Instant> pendingStates = new ConcurrentHashMap<>();
    private static final Duration STATE_TTL = Duration.ofMinutes(10);
    private static final int AUTH_MAX_ATTEMPTS = 5;
    private static final long AUTH_WINDOW_MS = 15 * 60 * 1000L;

    @Value("${google.client-id}")
    private String googleClientId;

    @Value("${google.client-secret}")
    private String googleClientSecret;

    @Value("${google.redirect-uri}")
    private String googleRedirectUri;

    @Value("${outlook.client-id}")
    private String outlookClientId;

    @Value("${outlook.client-secret}")
    private String outlookClientSecret;

    @Value("${outlook.redirect-uri}")
    private String outlookRedirectUri;

    @Value("${outlook.tenant:common}")
    private String outlookTenant;

    @GetMapping("/oauth2/{provider}")
    public ResponseEntity<Map<String, String>> initiateOAuth2(@PathVariable String provider) {
        var clientId = switch (provider) {
            case "google" -> googleClientId;
            case "outlook" -> outlookClientId;
            default -> throw new IllegalArgumentException("Unsupported provider: " + provider);
        };
        // Sin credenciales reales el proveedor muestra un error críptico; mejor decirlo acá.
        if (clientId == null || clientId.isBlank() || clientId.startsWith("your-")) {
            return ResponseEntity.badRequest().body(Map.of("error",
                    provider + " no está configurado: falta un client id real en .env"));
        }

        pendingStates.entrySet().removeIf(e -> e.getValue().isBefore(Instant.now()));
        var state = UUID.randomUUID().toString();
        pendingStates.put(state, Instant.now().plus(STATE_TTL));
        var authUrl = switch (provider) {
            case "google" -> "https://accounts.google.com/o/oauth2/v2/auth?" +
                    "client_id=" + googleClientId +
                    "&redirect_uri=" + googleRedirectUri +
                    "&response_type=code" +
                    // mail.google.com es lo único que habilita el borrado definitivo (messages.delete).
                    "&scope=email+profile+https://www.googleapis.com/auth/gmail.readonly+https://www.googleapis.com/auth/gmail.modify+https://www.googleapis.com/auth/gmail.send+https://mail.google.com/" +
                    "&access_type=offline" +
                    "&prompt=select_account+consent" +
                    "&state=" + state;
            // User.Read es obligatorio para Graph /me: sin él el login moría en el callback.
            case "outlook" -> "https://login.microsoftonline.com/" + outlookTenant +
                    "/oauth2/v2.0/authorize?" +
                    "client_id=" + outlookClientId +
                    "&redirect_uri=" + outlookRedirectUri +
                    "&response_type=code" +
                    "&scope=openid+email+profile+User.Read+Mail.Read+Mail.ReadWrite+offline_access" +
                    "&state=" + state;
            default -> throw new IllegalArgumentException("Unsupported provider: " + provider);
        };
        return ResponseEntity.ok(Map.of("authUrl", authUrl));
    }

    @PostMapping("/login")
    public ResponseEntity<?> loginSuperadmin(@RequestBody(required = false) Map<String, String> body,
                                             HttpServletRequest request) {
        if (!rateLimiter.allow("login:" + clientIp(request), AUTH_MAX_ATTEMPTS, AUTH_WINDOW_MS)) {
            return tooManyRequests();
        }
        try {
            var response = authService.loginSuperadmin(
                    body == null ? null : body.get("email"),
                    body == null ? null : body.get("password"));
            return ResponseEntity.ok(response);
        } catch (AccountAccessException e) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", e.getMessage()));
        }
    }

    @GetMapping("/access-status")
    public ResponseEntity<AccessStatusResponse> accessStatus(@RequestParam String email) {
        return ResponseEntity.ok(authService.accessStatus(email));
    }

    @PostMapping("/request-access")
    public ResponseEntity<?> requestAccess(@RequestBody(required = false) AccessRequestDto request,
                                           HttpServletRequest httpRequest) {
        if (!rateLimiter.allow("request:" + clientIp(httpRequest), AUTH_MAX_ATTEMPTS, AUTH_WINDOW_MS)) {
            return tooManyRequests();
        }
        if (request == null) {
            return ResponseEntity.badRequest().body(Map.of("error", "Datos incompletos."));
        }
        authService.requestAccess(request.email(), request.name(), request.message());
        return ResponseEntity.ok(Map.of("status", "PENDING"));
    }

    private ResponseEntity<Map<String, String>> tooManyRequests() {
        return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                .body(Map.of("error", "Demasiados intentos. Probá de nuevo en unos minutos."));
    }

    private String clientIp(HttpServletRequest request) {
        var forwarded = request.getHeader("X-Forwarded-For");
        return forwarded == null || forwarded.isBlank()
                ? request.getRemoteAddr()
                : forwarded.split(",")[0].trim();
    }

    @PostMapping("/callback/{provider}")
    public ResponseEntity<?> handleCallback(
            @PathVariable String provider,
            @Valid @RequestBody AuthRequest request) {
        pendingStates.entrySet().removeIf(e -> e.getValue().isBefore(Instant.now()));
        var state = request.getState();
        var expiry = (state == null || state.isBlank()) ? null : pendingStates.remove(state);
        if (expiry == null || expiry.isBefore(Instant.now())) {
            log.warn("OAuth callback rejected for provider={}: invalid or expired state", provider);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("error", "Invalid OAuth state"));
        }
        log.info("OAuth callback received for provider={}, code length={}", provider,
                request.getAuthorizationCode() != null ? request.getAuthorizationCode().length() : 0);
        try {
            log.info("Exchanging authorization code for tokens...");
            var result = exchangeCodeForToken(provider, request.getAuthorizationCode());
            var userInfo = (Map<String, Object>) result.get("user");
            var tokenData = (Map<String, Object>) result.get("token");
            log.info("Token exchange successful for email={}", userInfo.get("email"));

            log.info("Authenticating OAuth2 user...");
            var response = authService.authenticateOAuth2User(
                    provider,
                    userInfo.get("email").toString(),
                    userInfo.getOrDefault("name", "").toString(),
                    userInfo.get("id").toString(),
                    userInfo.getOrDefault("avatarUrl", "").toString()
            );
            log.info("User authenticated successfully, userId={}", response.getUserId());

            // El email de la respuesta es el del usuario ya encontrado: el del proveedor puede haber cambiado.
            var user = authService.findByEmail(response.getEmail());
            log.info("Saving OAuth token...");
            saveOAuthToken(user, provider, tokenData);
            log.info("OAuth token saved successfully");

            return ResponseEntity.ok(response);
        } catch (AccountAccessException e) {
            log.info("OAuth access denied for provider={}: {}", provider, e.getMessage());
            return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("error", e.getMessage()));
        } catch (Exception e) {
            log.error("OAuth callback failed for provider={}", provider, e);
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("error", "Error al autenticar con " + provider));
        }
    }

    private void saveOAuthToken(User user, String provider, Map<String, Object> tokenData) {
        var rawRefresh = tokenData.getOrDefault("refresh_token", "").toString();
        var token = OAuthToken.builder()
                .user(user)
                .provider(provider)
                .accessToken(tokenCryptoService.encrypt(tokenData.get("access_token").toString()))
                // El refresh vacío debe seguir vacío: solo se cifra si hay contenido.
                .refreshToken(rawRefresh.isBlank() ? rawRefresh : tokenCryptoService.encrypt(rawRefresh))
                .tokenType(tokenData.getOrDefault("token_type", "Bearer").toString())
                .scope(tokenData.getOrDefault("scope", "").toString())
                .build();
        if (tokenData.containsKey("expires_in")) {
            int expiresIn = ((Number) tokenData.get("expires_in")).intValue();
            token.setExpiresAt(Instant.now().plusSeconds(expiresIn));
        }
        oauthTokenRepository.findFirstByUserIdAndProviderOrderByCreatedAtDesc(user.getId(), provider)
                .ifPresentOrElse(
                        existing -> {
                            existing.setAccessToken(token.getAccessToken());
                            if (!token.getRefreshToken().isBlank()) existing.setRefreshToken(token.getRefreshToken());
                            if (token.getExpiresAt() != null) existing.setExpiresAt(token.getExpiresAt());
                            oauthTokenRepository.save(existing);
                        },
                        () -> oauthTokenRepository.save(token)
                );
    }

    @PostMapping("/refresh")
    public ResponseEntity<AuthResponse> refresh(@RequestBody(required = false) Map<String, String> body) {
        if (body == null || body.get("refreshToken") == null || body.get("refreshToken").isBlank()) {
            return ResponseEntity.badRequest().build();
        }
        try {
            var response = authService.refreshAccessToken(body.get("refreshToken"));
            return ResponseEntity.ok(response);
        } catch (com.emailfilter.exception.ResourceNotFoundException e) {
            // Un refresh inválido/vencido es 401, no un 500.
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> exchangeCodeForToken(String provider, String code) {
        return switch (provider) {
            case "google" -> exchangeGoogleCode(code);
            case "outlook" -> exchangeOutlookCode(code);
            default -> throw new IllegalArgumentException("Unsupported provider: " + provider);
        };
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> exchangeGoogleCode(String code) {
        var body = new LinkedMultiValueMap<String, String>();
        body.add("code", code);
        body.add("client_id", googleClientId);
        body.add("client_secret", googleClientSecret);
        body.add("redirect_uri", googleRedirectUri);
        body.add("grant_type", "authorization_code");

        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        var tokenResponse = restTemplate.exchange(
                "https://oauth2.googleapis.com/token",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                Map.class
        ).getBody();

        if (tokenResponse == null || !tokenResponse.containsKey("access_token")) {
            throw new RuntimeException("Failed to exchange Google authorization code for token");
        }

        var accessToken = tokenResponse.get("access_token").toString();

        var userHeaders = new HttpHeaders();
        userHeaders.setBearerAuth(accessToken);

        var userInfo = restTemplate.exchange(
                "https://www.googleapis.com/oauth2/v2/userinfo",
                HttpMethod.GET,
                new HttpEntity<>(userHeaders),
                Map.class
        ).getBody();

        if (userInfo == null) {
            throw new RuntimeException("Failed to fetch Google user info");
        }

        return Map.of(
                "user", Map.of(
                        "id", userInfo.getOrDefault("id", ""),
                        "email", userInfo.getOrDefault("email", ""),
                        "name", userInfo.getOrDefault("name", ""),
                        "avatarUrl", userInfo.getOrDefault("picture", "")
                ),
                "token", tokenResponse
        );
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> exchangeOutlookCode(String code) {
        var body = new LinkedMultiValueMap<String, String>();
        body.add("code", code);
        body.add("client_id", outlookClientId);
        body.add("client_secret", outlookClientSecret);
        body.add("redirect_uri", outlookRedirectUri);
        body.add("grant_type", "authorization_code");

        var headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        var tokenResponse = restTemplate.exchange(
                "https://login.microsoftonline.com/" + outlookTenant + "/oauth2/v2.0/token",
                HttpMethod.POST,
                new HttpEntity<>(body, headers),
                Map.class
        ).getBody();

        if (tokenResponse == null || !tokenResponse.containsKey("access_token")) {
            throw new RuntimeException("Failed to exchange Outlook authorization code for token");
        }

        var accessToken = tokenResponse.get("access_token").toString();

        var userHeaders = new HttpHeaders();
        userHeaders.setBearerAuth(accessToken);

        var userInfo = restTemplate.exchange(
                "https://graph.microsoft.com/v1.0/me",
                HttpMethod.GET,
                new HttpEntity<>(userHeaders),
                Map.class
        ).getBody();

        if (userInfo == null) {
            throw new RuntimeException("Failed to fetch Outlook user info");
        }

        String avatarUrl = "";
        try {
            var photoResponse = restTemplate.exchange(
                    "https://graph.microsoft.com/v1.0/me/photo/$value",
                    HttpMethod.GET,
                    new HttpEntity<>(userHeaders),
                    byte[].class
            );
            if (photoResponse.getBody() != null && photoResponse.getBody().length > 0) {
                avatarUrl = "data:image/jpeg;base64," +
                        java.util.Base64.getEncoder().encodeToString(photoResponse.getBody());
            }
        } catch (Exception e) {
            log.warn("Could not fetch Outlook user photo: {}", e.getMessage());
        }

        // Graph puede mandar "mail": null; Map.of no admite nulls y el login moría con 401.
        return Map.of(
                "user", Map.of(
                        "id", Objects.toString(userInfo.get("id"), ""),
                        "email", Objects.toString(userInfo.get("mail"),
                                Objects.toString(userInfo.get("userPrincipalName"), "")),
                        "name", Objects.toString(userInfo.get("displayName"), ""),
                        "avatarUrl", avatarUrl
                ),
                "token", tokenResponse
        );
    }
}
