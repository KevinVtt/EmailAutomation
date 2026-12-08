package com.emailfilter.service;

import com.emailfilter.exception.AccountAccessException;
import com.emailfilter.exception.ConflictException;
import com.emailfilter.model.User;
import com.emailfilter.model.UserRole;
import com.emailfilter.model.UserStatus;
import com.emailfilter.repository.UserRepository;
import com.emailfilter.security.JwtTokenProvider;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private JwtTokenProvider jwtTokenProvider;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        authService = new AuthService(userRepository, jwtTokenProvider);
        ReflectionTestUtils.setField(authService, "superadminEmail", "jefe@example.com");
    }

    @Test
    void authenticateOAuth2User_existingUser_returnsTokens() {
        var userId = UUID.randomUUID();
        var user = User.builder()
                .id(userId)
                .email("test@example.com")
                .name("Test User")
                .provider("google")
                .providerId("12345")
                .build();

        when(userRepository.findByProviderAndProviderId("google", "12345"))
                .thenReturn(Optional.of(user));
        when(jwtTokenProvider.generateAccessToken(userId, "test@example.com"))
                .thenReturn("access-token");
        when(jwtTokenProvider.generateRefreshToken(userId))
                .thenReturn("refresh-token");

        var result = authService.authenticateOAuth2User("google", "test@example.com", "Test User", "12345", "");

        assertNotNull(result);
        assertEquals(userId, result.getUserId());
        assertEquals("test@example.com", result.getEmail());
        assertEquals("access-token", result.getAccessToken());
        assertEquals("refresh-token", result.getRefreshToken());
        assertEquals("USER", result.getRole());
        assertFalse(result.getIsSuperAdmin());
        verify(userRepository, never()).save(any());
    }

    @Test
    void authenticateOAuth2User_newUser_createsPendingRequestWithoutTokens() {
        when(userRepository.findByProviderAndProviderId("google", "67890"))
                .thenReturn(Optional.empty());
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        var ex = assertThrows(AccountAccessException.class, () -> authService
                .authenticateOAuth2User("google", "new@example.com", "New User", "67890", ""));

        assertEquals("Tu solicitud está pendiente de aprobación.", ex.getMessage());
        var captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertEquals(UserStatus.PENDING, captor.getValue().getStatus());
        assertEquals(UserRole.USER, captor.getValue().getRole());
        assertFalse(captor.getValue().getActive());
        verify(jwtTokenProvider, never()).generateAccessToken(any(), any());
    }

    @Test
    void authenticateOAuth2User_rejectedUser_throws() {
        var user = User.builder()
                .id(UUID.randomUUID())
                .email("rejected@example.com")
                .provider("google")
                .providerId("1")
                .status(UserStatus.REJECTED)
                .active(false)
                .build();
        when(userRepository.findByProviderAndProviderId("google", "1")).thenReturn(Optional.of(user));

        var ex = assertThrows(AccountAccessException.class, () -> authService
                .authenticateOAuth2User("google", "rejected@example.com", "R", "1", ""));

        assertEquals("Tu solicitud fue rechazada.", ex.getMessage());
    }

    @Test
    void authenticateOAuth2User_inactiveUser_throws() {
        var user = User.builder()
                .id(UUID.randomUUID())
                .email("off@example.com")
                .provider("google")
                .providerId("2")
                .status(UserStatus.APPROVED)
                .active(false)
                .build();
        when(userRepository.findByProviderAndProviderId("google", "2")).thenReturn(Optional.of(user));

        var ex = assertThrows(AccountAccessException.class, () -> authService
                .authenticateOAuth2User("google", "off@example.com", "O", "2", ""));

        assertEquals("Tu cuenta está desactivada.", ex.getMessage());
    }

    @Test
    void authenticateOAuth2User_superadmin_isForcedToAdminApprovedAndActive() {
        var userId = UUID.randomUUID();
        var user = User.builder()
                .id(userId)
                .email("jefe@example.com")
                .name("Jefe")
                .provider("google")
                .providerId("3")
                .role(UserRole.USER)
                .status(UserStatus.REJECTED)
                .active(false)
                .build();
        when(userRepository.findByProviderAndProviderId("google", "3")).thenReturn(Optional.of(user));
        when(userRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));
        when(jwtTokenProvider.generateAccessToken(userId, "jefe@example.com")).thenReturn("a");
        when(jwtTokenProvider.generateRefreshToken(userId)).thenReturn("r");

        var result = authService.authenticateOAuth2User("google", "jefe@example.com", "Jefe", "3", "");

        assertEquals("ADMIN", result.getRole());
        assertTrue(result.getIsSuperAdmin());
        assertEquals(UserRole.ADMIN, user.getRole());
        assertEquals(UserStatus.APPROVED, user.getStatus());
        assertTrue(user.getActive());
    }

    @Test
    void refreshAccessToken_validToken_returnsNewTokens() {
        var userId = UUID.randomUUID();
        var user = User.builder()
                .id(userId)
                .email("test@example.com")
                .name("Test User")
                .build();

        when(jwtTokenProvider.validateToken("valid-refresh-token")).thenReturn(true);
        when(jwtTokenProvider.isRefreshToken("valid-refresh-token")).thenReturn(true);
        when(jwtTokenProvider.getUserIdFromToken("valid-refresh-token")).thenReturn(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));
        when(jwtTokenProvider.generateAccessToken(userId, "test@example.com")).thenReturn("new-access");
        when(jwtTokenProvider.generateRefreshToken(userId)).thenReturn("new-refresh");

        var result = authService.refreshAccessToken("valid-refresh-token");

        assertNotNull(result);
        assertEquals("new-access", result.getAccessToken());
        assertEquals("new-refresh", result.getRefreshToken());
    }

    @Test
    void refreshAccessToken_inactiveUser_throws() {
        var userId = UUID.randomUUID();
        var user = User.builder()
                .id(userId)
                .email("off@example.com")
                .active(false)
                .build();

        when(jwtTokenProvider.validateToken("refresh")).thenReturn(true);
        when(jwtTokenProvider.isRefreshToken("refresh")).thenReturn(true);
        when(jwtTokenProvider.getUserIdFromToken("refresh")).thenReturn(userId);
        when(userRepository.findById(userId)).thenReturn(Optional.of(user));

        assertThrows(AccountAccessException.class, () -> authService.refreshAccessToken("refresh"));
    }

    @Test
    void refreshAccessToken_invalidToken_throwsException() {
        when(jwtTokenProvider.validateToken("invalid-token")).thenReturn(false);

        assertThrows(RuntimeException.class, () -> authService.refreshAccessToken("invalid-token"));
    }

    /**
     * Un access token (firmado y válido) NO debe poder canjearse por un refresh
     * nuevo: si no, una sesión corta se extiende indefinidamente.
     */
    @Test
    void refreshAccessToken_accessToken_throwsException() {
        when(jwtTokenProvider.validateToken("access-token")).thenReturn(true);
        when(jwtTokenProvider.isRefreshToken("access-token")).thenReturn(false);

        assertThrows(RuntimeException.class, () -> authService.refreshAccessToken("access-token"));
    }

    @Test
    void authenticateOAuth2User_sameEmailDifferentProvider_reusesRow() {
        var userId = UUID.randomUUID();
        var existing = User.builder()
                .id(userId)
                .email("test@example.com")
                .provider("local")
                .providerId("test@example.com")
                .build();
        when(userRepository.findByProviderAndProviderId("google", "12345")).thenReturn(Optional.empty());
        when(userRepository.findByEmail("test@example.com")).thenReturn(Optional.of(existing));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));
        when(jwtTokenProvider.generateAccessToken(userId, "test@example.com")).thenReturn("access-token");
        when(jwtTokenProvider.generateRefreshToken(userId)).thenReturn("refresh-token");

        var result = authService.authenticateOAuth2User("google", "test@example.com", "Test", "12345", "");

        assertEquals("access-token", result.getAccessToken());
        assertEquals("google", existing.getProvider());
        assertEquals("12345", existing.getProviderId());
    }

    @Test
    void loginSuperadmin_validCredentials_createsAdminAndReturnsTokens() {
        ReflectionTestUtils.setField(authService, "superadminPassword", "admin");
        var saved = User.builder()
                .id(UUID.randomUUID())
                .email("jefe@example.com")
                .name("Superadmin")
                .provider("local")
                .providerId("jefe@example.com")
                .role(UserRole.ADMIN)
                .active(true)
                .status(UserStatus.APPROVED)
                .build();
        when(userRepository.findByEmail("jefe@example.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenReturn(saved);
        when(jwtTokenProvider.generateAccessToken(saved.getId(), saved.getEmail())).thenReturn("access-token");
        when(jwtTokenProvider.generateRefreshToken(saved.getId())).thenReturn("refresh-token");

        var result = authService.loginSuperadmin("Jefe@Example.com", "admin");

        assertEquals("access-token", result.getAccessToken());
        assertEquals("ADMIN", result.getRole());
        assertTrue(result.getIsSuperAdmin());
        ArgumentCaptor<User> captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        assertEquals(UserStatus.APPROVED, captor.getValue().getStatus());
        assertTrue(captor.getValue().getActive());
    }

    @Test
    void loginSuperadmin_wrongPassword_throws() {
        ReflectionTestUtils.setField(authService, "superadminPassword", "admin");

        assertThrows(AccountAccessException.class,
                () -> authService.loginSuperadmin("jefe@example.com", "otra"));
    }

    @Test
    void requestAccess_newUser_createsPendingRequest() {
        when(userRepository.findByEmail("nuevo@example.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        authService.requestAccess(" Nuevo@Example.com ", "Nuevo", "Necesito acceso");

        var captor = ArgumentCaptor.forClass(User.class);
        verify(userRepository).save(captor.capture());
        var saved = captor.getValue();
        assertEquals("nuevo@example.com", saved.getEmail());
        assertEquals("request", saved.getProvider());
        assertEquals(UserStatus.PENDING, saved.getStatus());
        assertEquals(UserRole.USER, saved.getRole());
        assertFalse(saved.getActive());
        assertEquals("Necesito acceso", saved.getRequestMessage());
    }

    @Test
    void requestAccess_existingApproved_throwsConflict() {
        var user = User.builder()
                .id(UUID.randomUUID())
                .email("aprobado@example.com")
                .status(UserStatus.APPROVED)
                .active(true)
                .build();
        when(userRepository.findByEmail("aprobado@example.com")).thenReturn(Optional.of(user));

        assertThrows(ConflictException.class,
                () -> authService.requestAccess("aprobado@example.com", "A", "Quiero entrar"));
        verify(userRepository, never()).save(any());
    }

    @Test
    void requestAccess_pending_updatesMessage() {
        var user = User.builder()
                .id(UUID.randomUUID())
                .email("pendiente@example.com")
                .status(UserStatus.PENDING)
                .active(false)
                .requestMessage("viejo")
                .build();
        when(userRepository.findByEmail("pendiente@example.com")).thenReturn(Optional.of(user));
        when(userRepository.save(any(User.class))).thenAnswer(inv -> inv.getArgument(0));

        authService.requestAccess("pendiente@example.com", "P", "mensaje nuevo");

        assertEquals("mensaje nuevo", user.getRequestMessage());
        assertFalse(user.getActive());
        verify(userRepository).save(user);
    }

    @Test
    void requestAccess_emailTooLong_throws() {
        var email = "a".repeat(250) + "@x.com";

        assertThrows(IllegalArgumentException.class,
                () -> authService.requestAccess(email, "Largo", "Quiero entrar"));
        verify(userRepository, never()).save(any());
    }

    @Test
    void requestAccess_uniqueRace_throwsConflict() {
        when(userRepository.findByEmail("carrera@example.com")).thenReturn(Optional.empty());
        when(userRepository.save(any(User.class)))
                .thenThrow(new DataIntegrityViolationException("unique"));

        assertThrows(ConflictException.class,
                () -> authService.requestAccess("carrera@example.com", "C", "Quiero entrar"));
    }

    @Test
    void accessStatus_returnsEachState() {
        when(userRepository.findByEmail("pendiente@example.com")).thenReturn(Optional.of(
                User.builder().email("pendiente@example.com").status(UserStatus.PENDING).build()));
        when(userRepository.findByEmail("rechazado@example.com")).thenReturn(Optional.of(
                User.builder().email("rechazado@example.com").status(UserStatus.REJECTED).build()));
        when(userRepository.findByEmail("inactivo@example.com")).thenReturn(Optional.of(
                User.builder().email("inactivo@example.com").status(UserStatus.APPROVED).active(false).build()));
        when(userRepository.findByEmail("aprobado@example.com")).thenReturn(Optional.of(
                User.builder().email("aprobado@example.com").status(UserStatus.APPROVED).active(true).build()));
        when(userRepository.findByEmail("legacy@example.com")).thenReturn(Optional.of(
                User.builder().email("legacy@example.com").active(true).build()));

        assertEquals("PENDING", authService.accessStatus("pendiente@example.com").status());
        assertEquals("REJECTED", authService.accessStatus("rechazado@example.com").status());
        assertEquals("INACTIVE", authService.accessStatus("inactivo@example.com").status());
        assertEquals("APPROVED", authService.accessStatus("aprobado@example.com").status());
        assertEquals("APPROVED", authService.accessStatus("legacy@example.com").status());
        ReflectionTestUtils.setField(authService, "superadminPassword", "admin");
        assertEquals("LOCAL", authService.accessStatus("jefe@example.com").status());
        assertEquals("NONE", authService.accessStatus("nadie@example.com").status());
    }

    @Test
    void accessStatus_superadminWithoutPassword_offersGoogle() {
        assertEquals("APPROVED", authService.accessStatus("jefe@example.com").status());
    }
}
