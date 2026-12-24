package com.codeliveapp.codelive_api.auth.dto;

import java.util.UUID;

public record UserResponse(UUID id, String email) {
}
