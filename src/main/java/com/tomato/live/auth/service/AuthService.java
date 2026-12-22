
package com.tomato.live.auth.service;

import com.tomato.live.auth.dto.RegisterRequest;
import com.tomato.live.auth.entity.User;
import com.tomato.live.auth.enums.Role;
import com.tomato.live.auth.repository.UserRepository;
import com.tomato.live.common.exception.EmailAlreadyExistsException;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Set;

import com.tomato.live.auth.dto.AuthResponse;
import com.tomato.live.auth.dto.LoginRequest;
import com.tomato.live.auth.security.JwtService;
import com.tomato.live.common.exception.InvalidCredentialsException;
import java.util.stream.Collectors;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    private final JwtService jwtService;

    public AuthService(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            JwtService jwtService) {

        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
    }

    @Transactional
    public User register(RegisterRequest request) {

        // 1. Check whether email already exists
    	if (userRepository.existsByEmail(request.email())) {
    	    throw new EmailAlreadyExistsException("Email is already registered");
    	}

        // 2. Check BCrypt's 72-byte password limit
        int passwordBytes = request.password()
                .getBytes(StandardCharsets.UTF_8).length;

        if (passwordBytes > 72) {
            throw new IllegalArgumentException(
                    "Password cannot exceed 72 UTF-8 bytes"
            );
        }

        // 3. Hash the password
        String encodedPassword =
                passwordEncoder.encode(request.password());

        // 4. Assign CUSTOMER role
        User user = new User(
                request.name(),
                request.email(),
                encodedPassword,
                Set.of(Role.CUSTOMER)
        );

        // 5. Save user in PostgreSQL
        return userRepository.save(user);
    }
    

	public AuthResponse login(LoginRequest request) {
	
	    User user = userRepository.findByEmail(request.email())
	            .orElseThrow(() ->
	                    new InvalidCredentialsException(
	                            "Invalid email or password"
	                    )
	            );
	
	    boolean passwordMatches = passwordEncoder.matches(
	            request.password(),
	            user.getPassword()
	    );
	
	    if (!passwordMatches) {
	        throw new InvalidCredentialsException(
	                "Invalid email or password"
	        );
	    }
	
	    Set<String> roles = user.getRoles()
	            .stream()
	            .map(Enum::name)
	            .collect(Collectors.toSet());
	
	    String token = jwtService.generateToken(
	            user.getId(),
	            user.getEmail(),
	            roles
	    );
	
	    return new AuthResponse(
	            token,
	            "Bearer",
	            user.getId(),
	            user.getName(),
	            user.getEmail(),
	            roles
	    );
	}

}
