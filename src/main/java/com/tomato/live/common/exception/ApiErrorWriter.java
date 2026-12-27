package com.tomato.live.common.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;

/**
 * Writes an ApiError straight into the HTTP response.
 *
 * Why is this needed? GlobalExceptionHandler only catches errors thrown INSIDE
 * controllers. Spring Security answers 401/403 earlier, in a filter, before any
 * controller runs - so the handler never sees them. The two security handlers
 * (RestAuthenticationEntryPoint, RestAccessDeniedHandler) use this class to
 * write the same JSON by hand.
 */
@Component
public class ApiErrorWriter {

    private final JsonMapper jsonMapper;

    public ApiErrorWriter(JsonMapper jsonMapper) {
        this.jsonMapper = jsonMapper;
    }

    public void write(HttpServletRequest request,
                      HttpServletResponse response,
                      HttpStatus status,
                      String message) throws IOException {

        ApiError body = ApiError.of(status, message, request.getRequestURI());

        response.setStatus(status.value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        response.getWriter().write(jsonMapper.writeValueAsString(body));
    }
}
