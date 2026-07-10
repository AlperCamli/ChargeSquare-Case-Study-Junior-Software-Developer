package com.chargesquare.session.common;

/** Standard error body, identical contract in both services. */
public record ErrorResponse(String error, String message) {
}
