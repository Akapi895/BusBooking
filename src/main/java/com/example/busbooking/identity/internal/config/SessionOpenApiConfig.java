package com.example.busbooking.identity.internal.config;

import com.example.busbooking.identity.internal.security.AuthSessionCookies;
import io.swagger.v3.oas.models.security.SecurityScheme;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class SessionOpenApiConfig {
    @Bean
    OpenApiCustomizer sessionSecurity(AuthSessionCookies cookies) {
        return api -> {
            api.getComponents()
                    .addSecuritySchemes("refreshCookie", cookie(cookies.refreshName()))
                    .addSecuritySchemes("csrfCookie", cookie(cookies.csrfName()))
                    .addSecuritySchemes("csrfHeader", new SecurityScheme().type(SecurityScheme.Type.APIKEY)
                            .in(SecurityScheme.In.HEADER).name("X-XSRF-TOKEN")
                            .description("Use the token from GET /api/auth/csrf with the accompanying CSRF cookie."));

            // A single requirement combines all three credentials. Separate requirements are alternatives.
            api.getPaths().values().forEach(path -> path.readOperations().forEach(operation -> {
                if (operation.getSecurity() == null) return;
                for (var requirement : operation.getSecurity()) {
                    if (requirement.containsKey("refreshCookie")) {
                        requirement.addList("csrfCookie").addList("csrfHeader");
                    }
                }
            }));
        };
    }

    private static SecurityScheme cookie(String name) {
        return new SecurityScheme().type(SecurityScheme.Type.APIKEY).in(SecurityScheme.In.COOKIE).name(name);
    }
}
