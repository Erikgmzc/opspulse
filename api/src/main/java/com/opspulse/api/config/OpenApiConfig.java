package com.opspulse.api.config;

import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {

    private static final String SECURITY_SCHEME_NAME = "bearerAuth";

    @Bean
    public OpenAPI  opspulseOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("OpsPulse API")
                        .version("v1")
                        .description("API REST para ingesta de eventos de integracion, gestion de incidencias y auditoria con RBAC (ADMIN, AGENT, VIEWER) y trazabilidad X-Trace-Id."))
                .addSecurityItem(new SecurityRequirement().addList(SECURITY_SCHEME_NAME))
                .components(new Components()
                        .addSecuritySchemes(SECURITY_SCHEME_NAME,
                                new SecurityScheme()
                                        .name(SECURITY_SCHEME_NAME)
                                        .type(SecurityScheme.Type.HTTP)
                                        .scheme("bearer")
                                        .bearerFormat("JWT")
                                        .description("Pega solo el valor de accessToken devuelto por /api/v1/auth/login (Swagger añade el prefijo 'Bearer ' automaticamente).")));
    }
    
}
