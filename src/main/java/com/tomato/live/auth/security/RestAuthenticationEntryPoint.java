package com.tomato.live.auth.security;

import com.tomato.live.common.exception.ApiErrorWriter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * Called by Spring Security when someone reaches a protected URL WITHOUT being
 * logged in (no token, bad token, expired token).  ->  401 in our JSON format.
 */
@Component
public class RestAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ApiErrorWriter errorWriter;

    public RestAuthenticationEntryPoint(ApiErrorWriter errorWriter) {
        this.errorWriter = errorWriter;
    }

    @Override
    public void commence(HttpServletRequest request,
                         HttpServletResponse response,
                         AuthenticationException authException) throws IOException {

        errorWriter.write(request, response, HttpStatus.UNAUTHORIZED,
                "Authentication required: send a valid token as 'Authorization: Bearer <token>'");
    }
}
