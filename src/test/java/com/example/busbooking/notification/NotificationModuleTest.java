package com.example.busbooking.notification;

import com.example.busbooking.notification.api.NotificationCommands;
import com.example.busbooking.notification.api.NotificationRequest;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.modulith.test.ApplicationModuleTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.convention.TestBean;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

@ApplicationModuleTest
@TestPropertySource(properties = {
        "auth.email-outbox.enabled=true",
        "auth.email-outbox.secret=YWJjZGVmZ2hpamtsbW5vcHFyc3R1dnd4eXowMTIzNDU="
})
@ActiveProfiles("test")
class NotificationModuleTest {
    @TestBean(methodName = "java.time.Clock#systemUTC") Clock clock;
    @Autowired NotificationCommands notifications;
    @Autowired JdbcTemplate jdbc;

    @Test
    @Transactional
    void onlyLatestVerificationJobRemainsPending() {
        long id = 987654321L;
        for (String code : new String[]{"111111", "222222"}) {
            notifications.enqueue(NotificationRequest.verifyEmail(id, "queue@example.com", code, Instant.now().plusSeconds(60)));
        }
        assertThat(jdbc.queryForObject("""
                SELECT count(*) FROM notification_jobs WHERE supersede_key = ? AND finished_at IS NULL
                """, Integer.class, "verify-email:" + id)).isOne();
    }
}
