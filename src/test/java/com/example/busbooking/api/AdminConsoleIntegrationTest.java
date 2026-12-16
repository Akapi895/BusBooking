package com.example.busbooking.api;

import com.example.busbooking.reservation.internal.booking.BookingService;
import com.example.busbooking.identity.internal.port.PasswordHasher;
import com.example.busbooking.identity.internal.port.TokenProvider;
import com.example.busbooking.identity.internal.port.TotpRepository;
import com.example.busbooking.identity.internal.security.Rfc6238TotpProvider;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
class AdminConsoleIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate sql;
    @Autowired TokenProvider tokens;
    @Autowired PasswordHasher passwords;
    @Autowired BookingService bookings;
    @Autowired TotpRepository totp;
    @Autowired ObjectMapper json;
    long admin, user, operator, origin, destination, route, vehicle, trip;
    String email, adminToken, userToken;
    static final String PASSWORD = "ConsoleTest2026!";

    @BeforeEach
    void fixture() {
        String suffix = UUID.randomUUID().toString(); email = "console." + suffix + "@example.com";
        String hash = passwords.hash(PASSWORD);
        admin = account(email, "ADMIN", hash); user = account("user." + email, "USER", hash);
        adminToken = tokens.issue(admin, 0).value(); userToken = tokens.issue(user, 0).value();
        operator = sql.queryForObject("INSERT INTO bus_operators(name,address,phone,email,status) VALUES (?, 'Address','0901234567',?,'ACTIVE') RETURNING id", Long.class, suffix, suffix + "@example.com");
        origin = location(suffix + " Origin"); destination = location(suffix + " Destination");
        route = sql.queryForObject("INSERT INTO routes(origin_id,destination_id,estimated_duration_minutes,status) VALUES (?,?,120,'ACTIVE') RETURNING id", Long.class, origin, destination);
        vehicle = sql.queryForObject("INSERT INTO vehicles(operator_id,license_plate,vehicle_type,seat_capacity,status) VALUES (?,?,'BUS',40,'ACTIVE') RETURNING id", Long.class, operator, "CT" + suffix.replace("-", "").substring(0,12).toUpperCase(java.util.Locale.ROOT));
        trip = sql.queryForObject("INSERT INTO trips(route_id,vehicle_id,departure_time,arrival_time,price,available_seats,seat_capacity,status) VALUES (?,?,localtimestamp + interval '20 days',localtimestamp + interval '20 days 2 hours',100000,40,40,'SCHEDULED') RETURNING id", Long.class, route, vehicle);
    }
    @AfterEach
    void cleanup() {
        sql.update("DELETE FROM bookings WHERE user_id IN (?,?)", admin,user);
        sql.update("DELETE FROM users WHERE id IN (?,?)", admin,user);
        sql.update("DELETE FROM trips WHERE id=?", trip); sql.update("DELETE FROM routes WHERE id=?", route);
        sql.update("DELETE FROM vehicles WHERE id=?", vehicle); sql.update("DELETE FROM bus_operators WHERE id=?", operator);
        sql.update("DELETE FROM locations WHERE id IN (?,?)", origin,destination);
    }
    @Test
    void onlyAdminCanReadEveryConsoleResourceAndTotpStatus() throws Exception {
        String statusPath = "/api/auth/2fa";
        mvc.perform(get(statusPath)).andExpect(status().isUnauthorized());
        mvc.perform(get(statusPath).header("Authorization", bearer(userToken))).andExpect(status().isForbidden());
        mvc.perform(get(statusPath).header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        String[] paths = {"/api/admin/locations", "/api/admin/operators", "/api/admin/routes",
                "/api/admin/vehicles", "/api/admin/trips", "/api/admin/bookings", "/api/admin/dashboard/summary"};
        for (String path : paths) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", bearer(userToken))).andExpect(status().isForbidden());
            mvc.perform(get(path).header("Authorization", bearer(adminToken))).andExpect(status().isForbidden());
        }
        markFixtureEnrolled();
        for (String path : paths) {
            mvc.perform(get(path).header("Authorization", bearer(adminToken))).andExpect(status().isOk());
        }
        // There is no role API: ADMIN finds no route, a USER is stopped by the /api/admin/** rule.
        mvc.perform(put("/api/admin/users/"+user+"/role").header("Authorization",bearer(adminToken))
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}")).andExpect(status().isNotFound());
        mvc.perform(put("/api/admin/users/"+user+"/role").header("Authorization",bearer(userToken))
                .contentType(MediaType.APPLICATION_JSON).content("{\"role\":\"ADMIN\"}")).andExpect(status().isForbidden());
    }
    @Test
    void dashboardMatchesPersistedCountsAndContainsNoIndividualRecords() throws Exception {
        markFixtureEnrolled();
        bookings.create(user, trip, "Console Passenger", "0901234567", 1);
        var result = mvc.perform(get("/api/admin/dashboard/summary").header("Authorization", bearer(adminToken)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.catalogue.locations").value(sql.queryForObject("SELECT count(*) FROM locations", Integer.class)))
                .andExpect(jsonPath("$.catalogue.operators").value(sql.queryForObject("SELECT count(*) FROM bus_operators", Integer.class)))
                .andExpect(jsonPath("$.catalogue.vehicles").value(sql.queryForObject("SELECT count(*) FROM vehicles", Integer.class)))
                .andExpect(jsonPath("$.catalogue.routes").value(sql.queryForObject("SELECT count(*) FROM routes", Integer.class)))
                .andReturn().getResponse();
        var dashboard = json.readTree(result.getContentAsByteArray());
        assertThat(dashboard.propertyNames()).containsExactlyInAnyOrder("catalogue", "trips", "bookings");
        for (var status : com.example.busbooking.reservation.api.read.TripStatus.values()) {
            assertThat(dashboard.get("trips").get(status.name()).asLong())
                    .isEqualTo(sql.queryForObject("SELECT count(*) FROM trips WHERE status=?", Long.class, status.name()));
        }
        for (var status : com.example.busbooking.reservation.internal.booking.BookingStatus.values()) {
            assertThat(dashboard.get("bookings").get(status.name()).asLong())
                    .isEqualTo(sql.queryForObject("SELECT count(*) FROM bookings WHERE status=?", Long.class, status.name()));
        }
    }

    @Test
    void adminTripsPageAndCountApplySameFilters() throws Exception {
        markFixtureEnrolled();
        long second = sql.queryForObject("""
                INSERT INTO trips(route_id, vehicle_id, departure_time, arrival_time, price, available_seats, seat_capacity, status)
                SELECT route_id, vehicle_id, departure_time + interval '1 day', arrival_time + interval '1 day',
                       price, available_seats, seat_capacity, status FROM trips WHERE id = ? RETURNING id
                """, Long.class, trip);
        try {
            mvc.perform(get("/api/admin/trips").header("Authorization", bearer(adminToken))
                            .param("routeId", Long.toString(route)).param("status", "SCHEDULED")
                            .param("page", "1").param("size", "1"))
                    .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "2"))
                    .andExpect(header().string("X-Total-Pages", "2")).andExpect(header().string("X-Page", "1"))
                    .andExpect(header().string("X-Page-Size", "1")).andExpect(jsonPath("$.length()").value(1))
                    .andExpect(jsonPath("$[0].id").value(second));
            var date = sql.queryForObject("SELECT departure_time::date FROM trips WHERE id=?", String.class, trip);
            mvc.perform(get("/api/admin/trips").header("Authorization", bearer(adminToken))
                            .param("routeId", Long.toString(route)).param("departureDate", date).param("size", "1"))
                    .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "1"))
                    .andExpect(jsonPath("$[0].id").value(trip));
            mvc.perform(get("/api/admin/trips").header("Authorization", bearer(adminToken))
                            .param("routeId", Long.toString(route)).param("status", "CANCELLED"))
                    .andExpect(status().isOk()).andExpect(header().string("X-Total-Count", "0"))
                    .andExpect(jsonPath("$.length()").value(0));
            mvc.perform(get("/api/admin/trips").header("Authorization", bearer(adminToken)).param("size", "101"))
                    .andExpect(status().isBadRequest());
        } finally {
            sql.update("DELETE FROM trips WHERE id=?", second);
        }
    }

    @Test
    void adminPaginationHeadersMatchFilteredDataAndValidateBounds() throws Exception {
        markFixtureEnrolled();
        for (int i=0;i<3;i++) bookings.create(user,trip,"Console Passenger","0901234567",1);
        mvc.perform(get("/api/admin/bookings").header("Authorization",bearer(adminToken)).param("userId",String.valueOf(user)).param("size","2"))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count","3"))
                .andExpect(header().string("X-Total-Pages","2")).andExpect(jsonPath("$.length()").value(2));
        mvc.perform(get("/api/admin/bookings").header("Authorization",bearer(adminToken)).param("userId",String.valueOf(user)).param("size","2").param("page","1"))
                .andExpect(status().isOk()).andExpect(header().string("X-Page","1")).andExpect(jsonPath("$.length()").value(1));
        mvc.perform(get("/api/admin/bookings").header("Authorization",bearer(adminToken)).param("userId",String.valueOf(user)).param("status","REFUND_PENDING"))
                .andExpect(status().isOk()).andExpect(header().string("X-Total-Count","0")).andExpect(header().string("X-Total-Pages","0"));
        for (String query : new String[]{"?page=-1","?size=101","?userId=0","?tripId=-1"}) mvc.perform(get("/api/admin/bookings"+query).header("Authorization",bearer(adminToken))).andExpect(status().isBadRequest());
    }
    @Test
    void totpEnrollmentCannotReplaceAnActiveFactorWithoutProofAndRequiresTheVerifiedSecret() throws Exception {
        mvc.perform(get("/api/auth/2fa").header("Authorization",bearer(adminToken))).andExpect(jsonPath("$.enabled").value(false));
        issueSetupCode(admin);
        var setup = mvc.perform(post("/api/auth/2fa/setup").header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("currentPassword", PASSWORD, "setupCode", "A1B2C3D4E5F6A1B2C3D4E5F6"))))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control","no-store")).andReturn();
        String secret = json.readTree(setup.getResponse().getContentAsString()).get("secret").asString();
        long step = Instant.now().getEpochSecond() / 30;
        String code = Rfc6238TotpProvider.generateCode(Rfc6238TotpProvider.decodeBase32(secret), step);
        mvc.perform(post("/api/auth/2fa/enable").header("Authorization", bearer(adminToken))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("code",code))))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/auth/2fa").header("Authorization", bearer(adminToken)))
                .andExpect(status().isUnauthorized());
        String enrolledToken = tokens.issue(admin, 1).value();
        byte[] before = totp.findByUserId(admin).orElseThrow().activeSecret();
        mvc.perform(post("/api/auth/2fa/setup").header("Authorization", bearer(enrolledToken))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("currentPassword", PASSWORD))))
                .andExpect(status().isBadRequest());
        assertThat(totp.findByUserId(admin).orElseThrow().activeSecret()).isEqualTo(before);
        mvc.perform(get("/api/auth/2fa").header("Authorization",bearer(enrolledToken)))
                .andExpect(jsonPath("$.enabled").value(true)).andExpect(jsonPath("$.setupPending").value(false));
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsBytes(Map.of("email",email,"password",PASSWORD))))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.error").value("TOTP_REQUIRED"));
    }

    @Test
    void adminRefreshLogoutAndUserBookingLifecycleKeepTheirAuthorization() throws Exception {
        var login=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsBytes(Map.of("email",email,"password",PASSWORD))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("ADMIN")).andReturn();
        Cookie refresh=login.getResponse().getCookies()[0];
        var csrf=mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn().getResponse();
        Cookie csrfCookie=csrf.getCookies()[0];
        String csrfToken=json.readTree(csrf.getContentAsString()).get("token").asString();
        var rotated=mvc.perform(post("/api/auth/refresh").cookie(refresh,csrfCookie).header("X-XSRF-TOKEN",csrfToken))
                .andExpect(status().isOk()).andExpect(jsonPath("$.user.role").value("ADMIN")).andReturn();
        String access=json.readTree(rotated.getResponse().getContentAsString()).get("token").asString();
        mvc.perform(post("/api/auth/logout").cookie(rotated.getResponse().getCookies()[0],csrfCookie)
                .header("X-XSRF-TOKEN",csrfToken).header("Authorization",bearer(access))).andExpect(status().isNoContent());
        mvc.perform(get("/api/admin/trips").header("Authorization",bearer(access))).andExpect(status().isUnauthorized());
        var held=bookings.create(user,trip,"Console Passenger","0901234567",1);
        mvc.perform(post("/api/bookings/"+held.getId()+"/confirm").header("Authorization",bearer(userToken))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CONFIRMED"));
        mvc.perform(delete("/api/bookings/"+held.getId()).header("Authorization",bearer(userToken))).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("CANCELLED"));
    }
    private void markFixtureEnrolled() {
        sql.update("UPDATE users SET totp_enabled=TRUE, totp_secret_encrypted=? WHERE id=?", new byte[]{1}, admin);
        adminToken = tokens.issue(admin, 1).value();
    }

    private long account(String email,String role,String hash) { return sql.queryForObject("INSERT INTO users(full_name,email,password,phone,role_id,status,email_verified) VALUES ('Console',?,?,'0901234567',(SELECT id FROM roles WHERE name=?),'ACTIVE',TRUE) RETURNING id",Long.class,email,hash,role); }
    private long location(String name) { return sql.queryForObject("INSERT INTO locations(name,province,address) VALUES (?,'Test','Address') RETURNING id",Long.class,name); }
    private String bearer(String value) { return "Bearer "+value; }
    private void issueSetupCode(long userId) {
        sql.update("""
                UPDATE users SET totp_setup_code_hash = encode(sha256(convert_to('A1B2C3D4E5F6A1B2C3D4E5F6', 'UTF8')), 'hex'),
                                 totp_setup_code_expires_at = now() + interval '1 day' WHERE id = ?
                """, userId);
    }
}
