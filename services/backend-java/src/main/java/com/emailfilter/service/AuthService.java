package com.emailfilter.service;

import com.emailfilter.dto.AccessStatusResponse;
import com.emailfilter.dto.AuthResponse;
import com.emailfilter.exception.AccountAccessException;
import com.emailfilter.exception.ConflictException;
import com.emailfilter.exception.ResourceNotFoundException;
import com.emailfilter.model.User;
import com.emailfilter.model.UserRole;
import com.emailfilter.model.UserStatus;
import com.emailfilter.repository.UserRepository;
import com.emailfilter.security.JwtTokenProvider;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final JwtTokenProvider jwtTokenProvider;

    @Value("${app.superadmin-email:}")
    private String superadminEmail;

    @Value("${app.superadmin-password:}")
    private String superadminPassword;

    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");

    /**
     * Acceso local del superadmin (sin OAuth), pensado para la puesta en marcha:
     * permite aprobar al resto de las cuentas. Solo acepta las credenciales del env.
     */
    public AuthResponse loginSuperadmin(String email, String password) {
        if (superadminEmail == null || superadminEmail.isBlank()
                || superadminPassword == null || superadminPassword.isBlank()
                || email == null || !superadminEmail.equalsIgnoreCase(email)
                || password == null || !superadminPassword.equals(password)) {
            throw new AccountAccessException("Credenciales inválidas.");
        }
        var user = userRepository.findByEmail(superadminEmail).orElseGet(() -> User.builder()
                .email(superadminEmail)
                .name("Superadmin")
                .provider("local")
                .providerId(superadminEmail)
                .role(UserRole.ADMIN)
                .active(true)
                .status(UserStatus.APPROVED)
                .build());
        user.setRole(UserRole.ADMIN);
        user.setStatus(UserStatus.APPROVED);
        user.setActive(true);
        user = userRepository.save(user);
        return buildAuthResponse(user);
    }

    /**
     * Sin @Transactional a propósito: si la cuenta es nueva y queda PENDING, la fila debe
     * persistir aunque la respuesta sea 403 (si no, la solicitud desaparece).
     */
    public AuthResponse authenticateOAuth2User(String provider, String email, String name,
                                                String providerId, String avatarUrl) {
        // El email es único: un alta local (login del superadmin) o un cambio de proveedor
        // ya pudo crear la fila. Sin este fallback el INSERT choca con la unique y el
        // callback devolvía el 401 genérico.
        var existing = userRepository.findByProviderAndProviderId(provider, providerId)
                .or(() -> userRepository.findByEmail(email));
        var user = existing.orElseGet(() -> User.builder()
                .email(email)
                .name(name)
                .provider(provider)
                .providerId(providerId)
                .avatarUrl(avatarUrl)
                .role(UserRole.USER)
                .active(false)
                .status(UserStatus.PENDING)
                .build());
        boolean changed = existing.isEmpty();
        if (!provider.equals(user.getProvider())
                || !java.util.Objects.equals(providerId, user.getProviderId())) {
            user.setProvider(provider);
            user.setProviderId(providerId);
            changed = true;
        }

        if (isSuperAdmin(user.getEmail())) {
            boolean superadminChanged = user.getRole() != UserRole.ADMIN
                    || user.getStatus() != UserStatus.APPROVED
                    || !Boolean.TRUE.equals(user.getActive());
            if (superadminChanged) {
                user.setRole(UserRole.ADMIN);
                user.setStatus(UserStatus.APPROVED);
                user.setActive(true);
                changed = true;
            }
        }

        if (changed) {
            user = userRepository.save(user);
        }
        assertCanAccess(user);
        return buildAuthResponse(user);
    }

    public User findByEmail(String email) {
        return userRepository.findByEmail(email)
                .orElseThrow(() -> new ResourceNotFoundException("User not found: " + email));
    }

    /** Estado de acceso por email, para que el login no mande a Google a quien no está aprobado. */
    public AccessStatusResponse accessStatus(String email) {
        var normalized = normalizeEmail(email);
        if (normalized == null) {
            return new AccessStatusResponse("NONE");
        }
        if (isSuperAdmin(normalized)) {
            // Sin password local no hay forma de entrar como superadmin; que el login
            // ofrezca Google en vez de un formulario que siempre falla.
            return new AccessStatusResponse(
                    superadminPassword == null || superadminPassword.isBlank() ? "APPROVED" : "LOCAL");
        }
        return userRepository.findByEmail(normalized)
                .map(this::statusOf)
                .orElseGet(() -> new AccessStatusResponse("NONE"));
    }

    private AccessStatusResponse statusOf(User user) {
        if (user.getStatus() == UserStatus.PENDING) {
            return new AccessStatusResponse("PENDING");
        }
        if (user.getStatus() == UserStatus.REJECTED) {
            return new AccessStatusResponse("REJECTED");
        }
        if (!Boolean.TRUE.equals(user.getActive())) {
            return new AccessStatusResponse("INACTIVE");
        }
        return new AccessStatusResponse("APPROVED");
    }

    /**
     * Solicitud de acceso sin OAuth: crea o actualiza la fila PENDING para que el
     * administrador la vea en el panel. No otorga tokens ni acceso.
     */
    public void requestAccess(String email, String name, String message) {
        var normalized = normalizeEmail(email);
        if (normalized == null || !EMAIL_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException("Ingresá un email válido.");
        }
        if (normalized.length() > 255) {
            throw new IllegalArgumentException("El email es demasiado largo.");
        }
        var text = message == null ? "" : message.trim();
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Escribí un mensaje para el administrador.");
        }
        if (text.length() > 1000) {
            throw new IllegalArgumentException("El mensaje no puede superar los 1000 caracteres.");
        }
        var cleanName = name == null ? null : name.trim();
        if (cleanName != null && cleanName.length() > 255) {
            throw new IllegalArgumentException("El nombre es demasiado largo.");
        }
        if (isSuperAdmin(normalized)) {
            throw new ConflictException("Esta cuenta ya tiene acceso.");
        }

        var existing = userRepository.findByEmail(normalized).orElse(null);
        if (existing != null && existing.getStatus() == UserStatus.PENDING) {
            existing.setRequestMessage(text);
            existing.setActive(false);
            if (cleanName != null && !cleanName.isBlank()) {
                existing.setName(cleanName);
            }
            userRepository.save(existing);
            return;
        }
        if (existing != null && (existing.getStatus() == UserStatus.APPROVED || existing.getStatus() == null)
                && Boolean.TRUE.equals(existing.getActive())) {
            throw new ConflictException("Esta cuenta ya tiene acceso. Iniciá sesión con Google.");
        }

        var user = existing != null ? existing : User.builder()
                .email(normalized)
                .provider("request")
                .role(UserRole.USER)
                .build();
        user.setName(cleanName != null && !cleanName.isBlank() ? cleanName : normalized);
        user.setStatus(UserStatus.PENDING);
        user.setActive(false);
        user.setRequestMessage(text);
        try {
            userRepository.save(user);
        } catch (DataIntegrityViolationException e) {
            // Dos solicitudes simultáneas del mismo email chocan con el UNIQUE.
            throw new ConflictException("Ya existe una solicitud para este email.");
        }
    }

    private String normalizeEmail(String email) {
        if (email == null || email.isBlank()) {
            return null;
        }
        return email.trim().toLowerCase(Locale.ROOT);
    }

    public AuthResponse refreshAccessToken(String refreshToken) {
        if (!jwtTokenProvider.validateToken(refreshToken) || !jwtTokenProvider.isRefreshToken(refreshToken)) {
            throw new ResourceNotFoundException("Invalid refresh token");
        }
        var userId = jwtTokenProvider.getUserIdFromToken(refreshToken);
        var user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User not found"));

        assertCanAccess(user);
        return buildAuthResponse(user);
    }

    private void assertCanAccess(User user) {
        if (user.getStatus() == UserStatus.PENDING) {
            throw new AccountAccessException("Tu solicitud está pendiente de aprobación.");
        }
        if (user.getStatus() == UserStatus.REJECTED) {
            throw new AccountAccessException("Tu solicitud fue rechazada.");
        }
        if (!Boolean.TRUE.equals(user.getActive())) {
            throw new AccountAccessException("Tu cuenta está desactivada.");
        }
    }

    private boolean isSuperAdmin(String email) {
        return superadminEmail != null && !superadminEmail.isBlank()
                && superadminEmail.equalsIgnoreCase(email);
    }

    private AuthResponse buildAuthResponse(User user) {
        return AuthResponse.builder()
                .userId(user.getId())
                .email(user.getEmail())
                .name(user.getName())
                .accessToken(jwtTokenProvider.generateAccessToken(user.getId(), user.getEmail()))
                .refreshToken(jwtTokenProvider.generateRefreshToken(user.getId()))
                .avatarUrl(user.getAvatarUrl())
                .role((user.getRole() != null ? user.getRole() : UserRole.USER).name())
                .isSuperAdmin(isSuperAdmin(user.getEmail()))
                .build();
    }
}
