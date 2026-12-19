package com.example.busbooking.platform.internal.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.headers.Header;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import io.swagger.v3.oas.models.responses.ApiResponse;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.security.SecurityScheme;

import java.util.Set;
import org.springdoc.core.customizers.OpenApiCustomizer;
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

    private static ApiResponse error(String description) {
        return new ApiResponse().description(description).content(new Content()
                .addMediaType("application/json", new MediaType()
                        .schema(new Schema<>().$ref("#/components/schemas/ErrorResponse"))));
    }

    private static ApiResponse response(String name) {
        return new ApiResponse().$ref("#/components/responses/" + name);
    }

    @Bean
    OpenApiCustomizer errorContracts() {
        return api -> {
            api.getComponents()
                    .addResponses("InvalidRequest", error("Invalid parameters, input or business state"))
                    .addResponses("Unauthorized", error("UNAUTHORIZED: missing, invalid or expired access token")
                            .addHeaderObject("WWW-Authenticate", new Header().schema(new StringSchema().example("Bearer"))))
                    .addResponses("AdminRequired", error("FORBIDDEN: ADMIN with completed 2FA required"))
                    .addResponses("AdminEnrollment", error("FORBIDDEN: ADMIN role required"))
                    .addResponses("UserRequired", error("FORBIDDEN: USER role required"))
                    .addResponses("BookingAccess", error("FORBIDDEN: USER or ADMIN with completed 2FA required"))
                    .addResponses("NotFound", error("NOT_FOUND: requested or referenced resource does not exist"))
                    .addResponses("BookingNotFound", error("NOT_FOUND: booking does not exist or belongs to another USER"))
                    .addResponses("CatalogueConflict", error("Duplicate entry or conflict with catalogue usage rules"))
                    .addResponses("TripConflict", error("TRIP_CONFLICT: scheduling, capacity or trip state conflict"));

            api.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
                var responses = operation.getResponses();
                boolean admin = path.startsWith("/api/admin/");
                boolean booking = path.startsWith("/api/bookings/");
                boolean create = method == PathItem.HttpMethod.POST;
                boolean byId = path.contains("{");
                if (operation.getSecurity() != null && operation.getSecurity().stream()
                        .anyMatch(requirement -> requirement.containsKey("bearerAuth"))) {
                    responses.putIfAbsent("401", response("Unauthorized"));
                }
                if (admin) {
                    responses.putIfAbsent("403", response("AdminRequired"));
                } else if (path.startsWith("/api/auth/2fa")) {
                    responses.putIfAbsent("403", response("AdminEnrollment"));
                } else if (booking) {
                    responses.putIfAbsent("403", response("BookingAccess"));
                } else if (path.equals("/api/bookings") || path.equals("/api/users/me/bookings")) {
                    responses.putIfAbsent("403", response("UserRequired"));
                }
                if (operation.getRequestBody() != null || operation.getParameters() != null) {
                    responses.putIfAbsent("400", response("InvalidRequest"));
                }
                if (byId || (create && Set.of("/api/bookings", "/api/admin/trips",
                        "/api/admin/vehicles", "/api/admin/routes").contains(path))) {
                    responses.putIfAbsent("404", response(booking ? "BookingNotFound" : "NotFound"));
                }
                if (admin && method != PathItem.HttpMethod.GET && !path.startsWith("/api/admin/bookings/")) {
                    responses.putIfAbsent("409", response(path.startsWith("/api/admin/trips")
                            ? "TripConflict" : "CatalogueConflict"));
                }
            }));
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
