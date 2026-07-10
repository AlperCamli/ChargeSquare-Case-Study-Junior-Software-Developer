package com.chargesquare.station.common;

import org.springframework.http.HttpStatus;

/**
 * Base class for expected domain errors. Carries the HTTP status and the
 * machine-readable error code of the standard error contract.
 */
public abstract class ApiException extends RuntimeException {

	private final HttpStatus status;
	private final String code;

	protected ApiException(HttpStatus status, String code, String message) {
		super(message);
		this.status = status;
		this.code = code;
	}

	public HttpStatus getStatus() {
		return status;
	}

	public String getCode() {
		return code;
	}
}
