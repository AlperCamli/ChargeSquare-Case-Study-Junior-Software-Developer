package com.chargesquare.station.station;

import com.chargesquare.station.connector.ConnectorRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class StationService {

	private final StationRepository stationRepository;
	private final ConnectorRepository connectorRepository;

	public StationService(StationRepository stationRepository, ConnectorRepository connectorRepository) {
		this.stationRepository = stationRepository;
		this.connectorRepository = connectorRepository;
	}

	@Transactional(readOnly = true)
	public List<StationResponse> listStations() {
		return stationRepository.findAllByOrderById().stream()
				.map(station -> new StationResponse(
						station.getId(),
						station.getName(),
						connectorRepository.countByStationId(station.getId())))
				.toList();
	}
}
