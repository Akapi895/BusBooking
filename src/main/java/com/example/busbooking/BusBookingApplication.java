package com.example.busbooking;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.security.autoconfigure.UserDetailsServiceAutoConfiguration;

import java.util.Arrays;
import java.util.stream.Stream;

// API identity is loaded by our JWT filter; do not create Boot's fallback user/password.
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class BusBookingApplication {

	private static final String MIGRATE_ONLY = "app.migrate-only";

	public static void main(String[] args) {
		if (!migrateOnly(args)) {
			SpringApplication.run(BusBookingApplication.class, args);
			return;
		}
		// One-shot migrate job: run Flyway (with MigrationPreflight) and exit, without serving HTTP, running the
		// scheduled jobs or warming the read path. The long-running backend then needs no migration credentials.
		var application = new SpringApplication(BusBookingApplication.class);
		application.setWebApplicationType(WebApplicationType.NONE);
		String[] migrationArgs = Stream.concat(Arrays.stream(args), Stream.of(
				"--" + MIGRATE_ONLY + "=true", "--spring.flyway.enabled=true",
				"--catalogue.warmup-enabled=false", "--booking.warmup-enabled=false")).toArray(String[]::new);
		System.exit(SpringApplication.exit(application.run(migrationArgs)));
	}

	/** {@code APP_MIGRATE_ONLY=true}, {@code -Dapp.migrate-only=true} or {@code --app.migrate-only=true}. */
	static boolean migrateOnly(String[] args) {
		if (Arrays.asList(args).contains("--" + MIGRATE_ONLY + "=true")) return true;
		String value = System.getProperty(MIGRATE_ONLY, System.getenv("APP_MIGRATE_ONLY"));
		return Boolean.parseBoolean(value == null ? null : value.strip());
	}

}
