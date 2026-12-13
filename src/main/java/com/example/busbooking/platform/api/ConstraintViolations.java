package com.example.busbooking.platform.api;

import org.postgresql.util.PSQLException;

/** Match the PostgreSQL constraint field, including exclusion violations that Hibernate leaves unnamed. */
public final class ConstraintViolations {
    private ConstraintViolations() {}

    public static boolean violates(Throwable error, String... constraints) {
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            if (cause instanceof PSQLException pg && pg.getServerErrorMessage() != null) {
                String name = pg.getServerErrorMessage().getConstraint();
                for (String constraint : constraints) {
                    if (constraint.equals(name)) return true;
                }
            }
        }
        return false;
    }
}
