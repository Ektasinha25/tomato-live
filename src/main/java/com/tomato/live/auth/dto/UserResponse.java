package com.tomato.live.auth.dto;

import java.util.Set;

public record UserResponse(
        Long userId,
        String name,
        String email,
        Set<String> roles
) {}