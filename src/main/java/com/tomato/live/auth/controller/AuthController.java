package com.tomato.live.auth.controller;

import com.tomato.live.auth.dto.AuthResponse;
import com.tomato.live.auth.dto.LoginRequest;
import com.tomato.live.auth.dto.RegisterRequest;
import com.tomato.live.auth.dto.UserResponse;
import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.service.AuthService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;

import jakarta.validation.Valid;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.stream.Collectors;

// @SecurityRequirements with no arguments = "no token needed" for these endpoints
@Tag(name = "Auth", description = "Register and log in (public endpoints)")
@SecurityRequirements
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @Operation(
            summary = "Register a new user",
            description = "Always creates a CUSTOMER account. Restaurants, riders and admins "
                    + "are created another way (they cannot self-register).")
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
    

	@Operation(
	        summary = "Log in",
	        description = "Returns a JWT in accessToken. Click Authorize (top right) and paste it.")
	@PostMapping("/login")
	public ResponseEntity<AuthResponse> login(
	        @Valid @RequestBody LoginRequest request) {
	
	    AuthResponse response = authService.login(request);
	
	    return ResponseEntity.ok(response);
	}
	
	

}