package com.emailfilter.controller;

import com.emailfilter.dto.AdminUserResponse;
import com.emailfilter.dto.ChangeRoleRequest;
import com.emailfilter.service.UserAdminService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/admin/users")
@RequiredArgsConstructor
public class UserAdminController {

    private final UserAdminService userAdminService;

    @GetMapping
    public List<AdminUserResponse> list() {
        return userAdminService.list();
    }

    @PatchMapping("/{id}/approve")
    public AdminUserResponse approve(@PathVariable UUID id) {
        return userAdminService.approve(id);
    }

    @PatchMapping("/{id}/reject")
    public AdminUserResponse reject(@PathVariable UUID id) {
        return userAdminService.reject(id);
    }

    @PatchMapping("/{id}/activate")
    public AdminUserResponse activate(@PathVariable UUID id) {
        return userAdminService.activate(id);
    }

    @PatchMapping("/{id}/deactivate")
    public AdminUserResponse deactivate(@PathVariable UUID id) {
        return userAdminService.deactivate(id);
    }

    @PatchMapping("/{id}/role")
    public AdminUserResponse changeRole(@PathVariable UUID id,
                                        @RequestBody ChangeRoleRequest request,
                                        Authentication auth) {
        return userAdminService.changeRole(id, request.role(), UUID.fromString(auth.getName()));
    }
}
