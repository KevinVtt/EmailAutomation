package com.emailfilter.service;

import com.emailfilter.dto.AdminUserResponse;
import com.emailfilter.exception.AccountAccessException;
import com.emailfilter.exception.ConflictException;
import com.emailfilter.exception.ResourceNotFoundException;
import com.emailfilter.model.User;
import com.emailfilter.model.UserRole;
import com.emailfilter.model.UserStatus;
import com.emailfilter.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class UserAdminService {

    private final UserRepository userRepository;
    private final AccountMailService mailService;

    @Value("${app.superadmin-email:}")
    private String superadminEmail;

    public List<AdminUserResponse> list() {
        return userRepository.findAll().stream()
                .sorted(Comparator.comparing(User::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .map(this::toResponse)
                .toList();
    }

    public AdminUserResponse approve(UUID id) {
        var user = load(id);
        guardSuperadmin(user);
        user.setStatus(UserStatus.APPROVED);
        user.setActive(true);
        var saved = userRepository.save(user);
        mailService.sendAccessResult(saved, true);
        return toResponse(saved);
    }

    public AdminUserResponse reject(UUID id) {
        var user = load(id);
        guardSuperadmin(user);
        user.setStatus(UserStatus.REJECTED);
        user.setActive(false);
        var saved = userRepository.save(user);
        mailService.sendAccessResult(saved, false);
        return toResponse(saved);
    }

    public AdminUserResponse activate(UUID id) {
        var user = load(id);
        guardSuperadmin(user);
        user.setActive(true);
        if (user.getStatus() != UserStatus.APPROVED) {
            user.setStatus(UserStatus.APPROVED);
        }
        return toResponse(userRepository.save(user));
    }

    public AdminUserResponse deactivate(UUID id) {
        var user = load(id);
        guardSuperadmin(user);
        user.setActive(false);
        return toResponse(userRepository.save(user));
    }

    public AdminUserResponse changeRole(UUID id, UserRole role, UUID callerId) {
        var caller = load(callerId);
        if (!isSuperAdmin(caller)) {
            throw new AccountAccessException("Solo el superadmin puede cambiar roles.");
        }
        if (role == null) {
            throw new IllegalArgumentException("Rol inválido.");
        }
        var user = load(id);
        guardSuperadmin(user);
        user.setRole(role);
        return toResponse(userRepository.save(user));
    }

    private User load(UUID id) {
        return userRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Usuario no encontrado: " + id));
    }

    private void guardSuperadmin(User user) {
        if (isSuperAdmin(user)) {
            throw new ConflictException("El superadmin no se puede modificar.");
        }
    }

    private boolean isSuperAdmin(User user) {
        return superadminEmail != null && !superadminEmail.isBlank()
                && superadminEmail.equalsIgnoreCase(user.getEmail());
    }

    private AdminUserResponse toResponse(User user) {
        return AdminUserResponse.from(user, superadminEmail);
    }
}
