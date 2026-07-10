package com.chargesquare.session.session;

import com.chargesquare.session.common.ApiException;
import org.springframework.http.HttpStatus;

public class SessionNotActiveException extends ApiException {

	public SessionNotActiveException(long sessionId) {
		super(HttpStatus.CONFLICT, "SESSION_NOT_ACTIVE", "Session " + sessionId + " is not ACTIVE");
	}
}
