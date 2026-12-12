package com.example.busbooking.platform.api;

/**
 * The authenticated caller, as every module sees it. Identity's security principal implements it, so
 * controllers take {@code @AuthenticationPrincipal Actor} without depending on Identity.
 */
public interface Actor {
    Long userId();

    boolean isAdmin();
}
