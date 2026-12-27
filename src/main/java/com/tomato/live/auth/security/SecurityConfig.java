package com.tomato.live.auth.security;

import jakarta.servlet.DispatcherType;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtAuthenticationFilter jwtFilter,
                                                   RestAuthenticationEntryPoint authEntryPoint,
                                                   RestAccessDeniedHandler accessDeniedHandler)
            throws Exception {

        http
            .csrf(csrf -> csrf.disable())
            .formLogin(form -> form.disable())
            .httpBasic(basic -> basic.disable())
            .sessionManagement(session ->
                    session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))

            .authorizeHttpRequests(auth -> auth
                    // A live stream (SSE) is "re-dispatched" by the server when it ends. That
                    // second pass carries no token; the first pass already checked it.
                    .dispatcherTypeMatchers(DispatcherType.ASYNC).permitAll()
                    .requestMatchers(HttpMethod.POST,
                            "/api/auth/register", "/api/auth/login").permitAll()
                    .requestMatchers("/actuator/health", "/error").permitAll()

                    // Public docs (OpenAPI / Swagger UI)
                    .requestMatchers("/docs", "/docs/**", "/v3/api-docs/**",
                            "/swagger-ui/**", "/swagger-ui.html").permitAll()

                    // The payment provider has no JWT; it proves itself with an
                    // HMAC signature that the webhook handler verifies.
                    .requestMatchers(HttpMethod.POST, "/api/payments/webhook").permitAll()

                    // Test-actor creation: the evaluator has no token yet.
                    // The controller itself must refuse unless the env flag is on.
                    .requestMatchers(HttpMethod.POST, "/api/eval/actors").permitAll()

                    .requestMatchers(HttpMethod.POST, "/api/orders").hasRole("CUSTOMER")

                    // CUSTOMER is included so a customer can cancel their own order.
                    // The service decides which transitions each role may make.
                    .requestMatchers(HttpMethod.POST, "/api/orders/*/status")
                            .hasAnyRole("CUSTOMER", "RESTAURANT", "RIDER", "ADMIN")
                    .requestMatchers("/api/riders/**").hasRole("RIDER")
                    .requestMatchers("/api/admin/**").hasRole("ADMIN")
                    .anyRequest().authenticated())

            // Both answers use our standard JSON error format:
            //   no or bad token            -> 401 (RestAuthenticationEntryPoint)
            //   logged in, wrong role      -> 403 (RestAccessDeniedHandler)
            .exceptionHandling(e -> e
                    .authenticationEntryPoint(authEntryPoint)
                    .accessDeniedHandler(accessDeniedHandler))

            // read the token before Spring checks access
            .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }
}