package com.example.busbooking.platform.internal.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
public class OpenApiConfig {
    @Bean
    public org.springdoc.core.customizers.OpenApiCustomizer paginationContracts() {
        return api -> {
            for (String path : java.util.List.of("/api/trips", "/api/users/me/bookings", "/api/admin/bookings", "/api/admin/audit-logs", "/api/admin/trips")) {
                var item = api.getPaths().get(path);
                if (item == null || item.getGet() == null) continue;
                var operation = item.getGet();
                var response = operation.getResponses().get("200");
                if (response != null) {
                    for (String name : java.util.List.of("X-Page", "X-Page-Size", "X-Total-Count", "X-Total-Pages")) {
                        response.addHeaderObject(name, new io.swagger.v3.oas.models.headers.Header()
                                .description("Pagination metadata; page index is zero-based")
                                .schema(new io.swagger.v3.oas.models.media.IntegerSchema().format("int64")));
                    }
                }
                if (operation.getParameters() != null) for (var parameter : operation.getParameters()) {
                    if ("page".equals(parameter.getName())) parameter.getSchema().setMinimum(java.math.BigDecimal.ZERO);
                    if ("size".equals(parameter.getName())) {
                        parameter.getSchema().setMinimum(java.math.BigDecimal.ONE);
                        parameter.getSchema().setMaximum(java.math.BigDecimal.valueOf(100));
                    }
                }
            }
        };
    }

    @Bean
    public OpenAPI busBookingOpenAPI() {
        return new OpenAPI().info(new Info().title("Bus Booking API").version("1.1")
                .description("ADMIN and USER API. Register as USER, verify email OTP, then use Bearer JWT; ADMIN provisioning is operator-controlled."))
                .components(new Components().addSecuritySchemes("bearerAuth", new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP).scheme("bearer").bearerFormat("JWT")));
    }
}
