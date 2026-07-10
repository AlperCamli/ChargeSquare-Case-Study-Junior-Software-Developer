package com.chargesquare.session.station;

import com.chargesquare.session.common.ApiException;
import org.springframework.http.HttpStatus;

public class ConnectorOccupiedException extends ApiException {

	public ConnectorOccupiedException(long connectorId) {
		super(HttpStatus.CONFLICT, "CONNECTOR_OCCUPIED", "Connector " + connectorId + " is already OCCUPIED");
	}
}
