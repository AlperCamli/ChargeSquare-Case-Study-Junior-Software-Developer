package com.chargesquare.station.connector;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ConnectorController {

	private final ConnectorService connectorService;

	public ConnectorController(ConnectorService connectorService) {
		this.connectorService = connectorService;
	}

	@GetMapping("/connectors/{id}")
	public ConnectorResponse getConnector(@PathVariable long id) {
		return connectorService.getConnector(id);
	}
}
