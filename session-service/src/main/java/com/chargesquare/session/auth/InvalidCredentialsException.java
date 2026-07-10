package com.chargesquare.session.auth;

import com.chargesquare.session.common.ApiException;
import org.springframework.http.HttpStatus;

/**
 * Same message whether the username is unknown or the password is wrong —
 * a distinct message would let callers enumerate valid usernames.
 */
public class InvalidCredentialsException extends ApiException {

	public InvalidCredentialsException() {
		super(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Invalid username or password");
	}
}
