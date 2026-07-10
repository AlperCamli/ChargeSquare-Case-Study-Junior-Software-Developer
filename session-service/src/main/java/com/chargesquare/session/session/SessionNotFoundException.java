package com.chargesquare.session.session;

import com.chargesquare.session.common.ApiException;
import org.springframework.http.HttpStatus;

public class SessionNotFoundException extends ApiException {

	public SessionNotFoundException(long sessionId) {
		super(HttpStatus.NOT_FOUND, "SESSION_NOT_FOUND", "Session " + sessionId + " not found");
	}
}
