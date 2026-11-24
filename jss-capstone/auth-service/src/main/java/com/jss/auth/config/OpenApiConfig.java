package com.jss.auth.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    private static final String SECURITY_SCHEME_NAME = "JWT AUTHORIZATION";

    @Bean
    public OpenAPI authMicroserviceOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("Authentication Microservice API")
                        .description("REST APIs for user registration, login, JWT token generation, and verification in Job Search System (JSS)")
                        .version("1.0.0")
                        .contact(new Contact()
                                .name("Sathish Nadar")
                                .email("sathishmacbook01@gmail.com")))
                .addSecurityItem(new SecurityRequirement().addList(SECURITY_SCHEME_NAME))
                .components(new Components()
                        .addSecuritySchemes(SECURITY_SCHEME_NAME, new SecurityScheme()
                                .name(SECURITY_SCHEME_NAME)
                                .type(SecurityScheme.Type.HTTP)
                                .scheme("bearer")
                                .bearerFormat("JWT")
                                .description("Paste your JWT token obtained from /api/auth/login or /api/auth/register")));
    }
}
