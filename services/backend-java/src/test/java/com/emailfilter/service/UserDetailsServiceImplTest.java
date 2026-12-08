package com.emailfilter.service;

import com.emailfilter.model.User;
import com.emailfilter.model.UserRole;
import com.emailfilter.model.UserStatus;
import com.emailfilter.repository.UserRepository;
import com.emailfilter.security.UserDetailsServiceImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserDetailsServiceImplTest {

    @Mock
    private UserRepository userRepository;

    private UserDetailsServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new UserDetailsServiceImpl(userRepository);
    }

    @Test
    void pendingUser_isRejected() {
        var user = User.builder()
                .id(UUID.randomUUID())
                .email("pending@example.com")
                .status(UserStatus.PENDING)
                .active(false)
                .build();
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        assertThrows(UsernameNotFoundException.class, () -> service.loadUserById(user.getId()));
    }

    @Test
    void approvedAdmin_hasAdminAuthority() {
        var user = User.builder()
                .id(UUID.randomUUID())
                .email("admin@example.com")
                .role(UserRole.ADMIN)
                .status(UserStatus.APPROVED)
                .active(true)
                .build();
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        var details = service.loadUserById(user.getId());

        assertTrue(details.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN")));
    }

    @Test
    void legacyNullStatus_isTreatedAsApproved() {
        var user = User.builder()
                .id(UUID.randomUUID())
                .email("legacy@example.com")
                .active(true)
                .build();
        when(userRepository.findById(user.getId())).thenReturn(Optional.of(user));

        var details = service.loadUserById(user.getId());

        assertTrue(details.getAuthorities().stream()
                .anyMatch(a -> a.getAuthority().equals("ROLE_USER")));
    }
}
