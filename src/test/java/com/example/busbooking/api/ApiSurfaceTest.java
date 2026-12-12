package com.example.busbooking.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Freezes the HTTP surface (method + path). Moving controllers between modules must not add, drop or
 * rename an endpoint; an intended change updates api-surface.txt in the same commit.
 */
@SpringBootTest
@ActiveProfiles("test")
class ApiSurfaceTest {
    @Autowired
    @Qualifier("requestMappingHandlerMapping")
    RequestMappingHandlerMapping mappings;

    @Test
    void endpointsMatchTheRecordedSurface() throws IOException {
        var actual = new TreeSet<String>();
        mappings.getHandlerMethods().forEach((info, handler) -> {
            if (!handler.getBeanType().getPackageName().startsWith("com.example.busbooking")) return;
            var methods = info.getMethodsCondition().getMethods();
            for (String path : info.getPatternValues()) {
                if (methods.isEmpty()) actual.add("ANY " + path);
                methods.forEach(method -> actual.add(method + " " + path));
            }
        });
        Files.createDirectories(Path.of("target"));
        Files.write(Path.of("target", "api-surface.actual.txt"), actual, StandardCharsets.UTF_8);
        assertThat(new ArrayList<>(actual)).containsExactlyElementsOf(expected());
    }

    private List<String> expected() throws IOException {
        try (InputStream in = getClass().getResourceAsStream("/api-surface.txt")) {
            if (in == null) return List.of();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .map(String::strip).filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
        }
    }
}
