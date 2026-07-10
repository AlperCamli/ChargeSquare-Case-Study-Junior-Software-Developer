package com.chargesquare.session.station;

import com.chargesquare.session.common.ApiException;
import org.springframework.http.HttpStatus;

public class DependencyUnavailableException extends ApiException {

	public DependencyUnavailableException() {
		super(HttpStatus.SERVICE_UNAVAILABLE, "DEPENDENCY_UNAVAILABLE", "Station Service is unreachable");
	}
}
