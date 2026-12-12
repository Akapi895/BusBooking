package com.example.busbooking.data.adapter;

import java.sql.SQLException;

/**
 * Finds which database constraint rejected a write. PostgreSQL names the constraint in the
 * message of every violation (unique, check, foreign key and exclusion), while Hibernate only
 * extracts the name for some SQL states: an exclusion violation ({@code 23P01}) has none.
 */
final class ConstraintViolations {
    private ConstraintViolations() {}

    static boolean violates(Throwable error, String... constraints) {
        for (Throwable current = error; current != null; current = current.getCause()) {
            if (!(current instanceof SQLException) || current.getMessage() == null) continue;
            String message = current.getMessage();
            for (String constraint : constraints) {
                if (message.contains("\"" + constraint + "\"")) return true;
            }
        }
        return false;
    }
}
