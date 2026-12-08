package com.emailfilter.service;

import com.emailfilter.exception.AccountAccessException;
import com.emailfilter.exception.ConflictException;
import com.emailfilter.model.User;
import com.emailfilter.model.UserRole;
import com.emailfilter.model.UserStatus;
import com.emailfilter.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class UserAdminServiceTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private AccountMailService mailService;

    private UserAdminService service;

    @BeforeEach
    void setUp() {
        service = new UserAdminService(userRepository, mailService);
        ReflectionTestUtils.setField(service, "superadminEmail", "jefe@example.com");
    }

    private User user(String email, UserStatus status, boolean active) {
        return User.builder()
                .id(UUID.randomUUID())
                .email(email)
                .name("Nombre")
                .provider("google")
                .role(UserRole.USER)
                .status(status)
                .active(active)
                .build();
    }

    @Test
    void approve_activatesAndSendsApprovedMail() {
        var user = user("a@example.com", UserStatus.PENDING, false);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        var result = service.approve(user.getId());

        assertEquals(UserStatus.APPROVED, result.status());
        assertTrue(result.active());
        verify(mailService).sendAccessResult(user, true);
    }

    @Test
    void reject_marksRejectedAndSendsMail() {
        var user = user("a@example.com", UserStatus.PENDING, false);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        var result = service.reject(user.getId());

        assertEquals(UserStatus.REJECTED, result.status());
        assertFalse(result.active());
        verify(mailService).sendAccessResult(user, false);
    }

    @Test
    void activate_rejectedUserAlsoApproves() {
        var user = user("a@example.com", UserStatus.REJECTED, false);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        var result = service.activate(user.getId());

        assertTrue(result.active());
        assertEquals(UserStatus.APPROVED, result.status());
        verifyNoInteractions(mailService);
    }

    @Test
    void deactivate_onlyClearsActive() {
        var user = user("a@example.com", UserStatus.APPROVED, true);
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));
        when(userRepository.save(user)).thenReturn(user);

        var result = service.deactivate(user.getId());

        assertFalse(result.active());
        verifyNoInteractions(mailService);
    }

    @Test
    void superadmin_cannotBeRejected() {
        var boss = user("jefe@example.com", UserStatus.APPROVED, true);
        when(userRepository.findById(boss.getId())).thenReturn(Optional.of(boss));

        assertThrows(ConflictException.class, () -> service.reject(boss.getId()));
        verify(userRepository, never()).save(any());
    }

    @Test
    void changeRole_byNonSuperadmin_isForbidden() {
        var caller = user("admin@example.com", UserStatus.APPROVED, true);
        var target = user("b@example.com", UserStatus.APPROVED, true);
        when(userRepository.findById(caller.getId())).thenReturn(Optional.of(caller));

        assertThrows(AccountAccessException.class,
                () -> service.changeRole(target.getId(), UserRole.ADMIN, caller.getId()));
    }

    @Test
    void changeRole_bySuperadmin_updatesRole() {
        var caller = user("jefe@example.com", UserStatus.APPROVED, true);
        var target = user("b@example.com", UserStatus.APPROVED, true);
        when(userRepository.findById(caller.getId())).thenReturn(Optional.of(caller));
        when(userRepository.findById(target.getId())).thenReturn(Optional.of(target));
        when(userRepository.save(target)).thenReturn(target);

        var result = service.changeRole(target.getId(), UserRole.ADMIN, caller.getId());

        assertEquals(UserRole.ADMIN, result.role());
    }

    @Test
    void list_marksSuperadminByEmail() {
        var boss = user("jefe@example.com", UserStatus.APPROVED, true);
        var other = user("b@example.com", UserStatus.APPROVED, true);
        when(userRepository.findAll()).thenReturn(List.of(boss, other));

        var result = service.list();

        assertTrue(result.stream().filter(r -> r.email().equals("jefe@example.com"))
                .findFirst().orElseThrow().isSuperAdmin());
        assertFalse(result.stream().filter(r -> r.email().equals("b@example.com"))
                .findFirst().orElseThrow().isSuperAdmin());
    }
}
