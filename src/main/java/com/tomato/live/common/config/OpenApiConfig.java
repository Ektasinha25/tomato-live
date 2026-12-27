package com.tomato.live.common.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Describes the whole API once, for the Swagger page at /docs.
 *
 * The important part is the "bearerAuth" scheme: it adds an "Authorize"
 * button to Swagger UI. Paste the accessToken you get from /api/auth/login
 * and Swagger sends it as "Authorization: Bearer ..." on every request.
 */
@Configuration
public class OpenApiConfig {

    private static final String SCHEME_NAME = "bearerAuth";

    @Bean
    public OpenAPI tomatoLiveOpenApi() {
        return new OpenAPI()
                .info(new Info()
                        .title("Tomato Live API")
                        .version("0.0.1")
                        .description("Order dispatch and live-tracking backend. "
                                + "Log in at POST /api/auth/login, click Authorize, "
                                + "and paste the accessToken (without the word Bearer)."))
                .components(new Components()
                        .addSecuritySchemes(SCHEME_NAME, new SecurityScheme()
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")))
                // Every endpoint needs the token by default.
                // Public ones (register/login) opt out with @SecurityRequirements.
                .addSecurityItem(new SecurityRequirement().addList(SCHEME_NAME));
    }
}
