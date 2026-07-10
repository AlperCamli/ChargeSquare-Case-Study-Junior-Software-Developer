package com.chargesquare.session.station;

import com.chargesquare.session.common.ApiException;
import org.springframework.http.HttpStatus;

public class ConnectorNotFoundException extends ApiException {

	public ConnectorNotFoundException(long connectorId) {
		super(HttpStatus.NOT_FOUND, "CONNECTOR_NOT_FOUND", "Connector " + connectorId + " not found");
	}
}
