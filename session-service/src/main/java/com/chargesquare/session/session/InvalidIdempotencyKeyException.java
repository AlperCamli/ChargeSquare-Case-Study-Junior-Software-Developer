package com.chargesquare.session.session;

import com.chargesquare.session.common.ApiException;
import org.springframework.http.HttpStatus;

/** Invalid or misused Idempotency-Key header — an expected 400, never a 500. */
public class InvalidIdempotencyKeyException extends ApiException {

	public InvalidIdempotencyKeyException(String message) {
		super(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", message);
	}
}
