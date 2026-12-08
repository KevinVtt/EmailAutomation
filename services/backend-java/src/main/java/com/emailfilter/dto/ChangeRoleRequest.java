package com.emailfilter.dto;

import com.emailfilter.model.UserRole;

public record ChangeRoleRequest(UserRole role) {
}
