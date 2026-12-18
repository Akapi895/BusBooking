package com.example.busbooking.platform.internal.config;

import com.example.busbooking.platform.api.RequestTiming;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.jdbc.autoconfigure.DataSourceProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.Ordered;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.regex.Pattern;

@Configuration(proxyBeanMethods = false)
@Profile("dev & request-timing & !prod")
class RequestTimingConfig {
    static class TimedPool extends HikariDataSource {
        @Override
        public Connection getConnection() throws SQLException {
            String previous = RequestTiming.acquiringConnection();
            try {
                return super.getConnection();
            } finally {
                if (previous != null) RequestTiming.phase(previous);
            }
        }
    }

    @Bean
    @ConfigurationProperties("spring.datasource.hikari")
    TimedPool dataSource(DataSourceProperties properties) {
        var pool = new TimedPool();
        pool.setJdbcUrl(properties.determineUrl());
        pool.setUsername(properties.determineUsername());
        pool.setPassword(properties.determinePassword());
        pool.setDriverClassName(properties.determineDriverClassName());
        return pool;
    }

    @Bean
    FilterRegistrationBean<OncePerRequestFilter> requestTimingFilter() {
        var log = LoggerFactory.getLogger(RequestTimingConfig.class);
        var sample = Pattern.compile("asr02-[0-9a-f]{32}");
        var filter = new OncePerRequestFilter() {
            @Override
            protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                            FilterChain chain) throws ServletException, IOException {
                String id = request.getHeader("X-Request-Id");
                if (id == null || !sample.matcher(id).matches() || !"POST".equals(request.getMethod())
                        || !"/api/bookings".equals(request.getRequestURI())) {
                    chain.doFilter(request, response);
                    return;
                }
                RequestTiming.begin();
                try {
                    chain.doFilter(request, response);
                } finally {
                    log.info("asr02_ns {} {}", id, RequestTiming.finish());
                }
            }
        };
        var registration = new FilterRegistrationBean<OncePerRequestFilter>(filter);
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 5);
        return registration;
    }
}
