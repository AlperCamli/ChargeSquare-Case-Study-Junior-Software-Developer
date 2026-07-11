package com.chargesquare.session.session;

import com.chargesquare.session.common.ApiException;
import org.springframework.http.HttpStatus;

public class SessionAlreadyActiveException extends ApiException {

	public SessionAlreadyActiveException(long userId) {
		super(HttpStatus.CONFLICT, "SESSION_ALREADY_ACTIVE",
				"User " + userId + " already has an ACTIVE session");
	}
}
