package com.chargesquare.station.station;

import com.chargesquare.station.connector.ConnectorResponse;
import com.chargesquare.station.connector.ConnectorService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
public class StationController {

	private final ConnectorService connectorService;

	public StationController(ConnectorService connectorService) {
		this.connectorService = connectorService;
	}

	@GetMapping("/stations/{id}/connectors")
	public List<ConnectorResponse> getStationConnectors(@PathVariable long id) {
		return connectorService.getStationConnectors(id);
	}
}
