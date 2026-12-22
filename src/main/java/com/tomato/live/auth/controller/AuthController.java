package com.tomato.live.auth.controller;

import com.tomato.live.auth.dto.AuthResponse;
import com.tomato.live.auth.dto.LoginRequest;
import com.tomato.live.auth.dto.RegisterRequest;
import com.tomato.live.auth.dto.UserResponse;
import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.service.AuthService;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(
            @Valid @RequestBody RegisterRequest request) {

        User user = authService.register(request);

        UserResponse response = new UserResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRoles()
                        .stream()
                        .map(Enum::name)
                        .collect(Collectors.toSet())
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }
    

	@PostMapping("/login")
	public ResponseEntity<AuthResponse> login(
	        @Valid @RequestBody LoginRequest request) {
	
	    AuthResponse response = authService.login(request);
	
	    return ResponseEntity.ok(response);
	}
	
	@GetMapping("/me")
	public String me(org.springframework.security.core.Authentication authentication) {
	    return authentication.getName();
	}

}