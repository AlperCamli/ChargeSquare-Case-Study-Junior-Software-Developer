package com.chargesquare.station.connector;

import com.chargesquare.station.station.StationNotFoundException;
import com.chargesquare.station.station.StationRepository;
import com.chargesquare.station.tariff.Tariff;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ConnectorService {

	private static final Logger log = LoggerFactory.getLogger(ConnectorService.class);

	private final ConnectorRepository connectorRepository;
	private final StationRepository stationRepository;

	public ConnectorService(ConnectorRepository connectorRepository, StationRepository stationRepository) {
		this.connectorRepository = connectorRepository;
		this.stationRepository = stationRepository;
	}

	@Transactional(readOnly = true)
	public ConnectorResponse getConnector(long connectorId) {
		Connector connector = connectorRepository.findById(connectorId)
				.orElseThrow(() -> new ConnectorNotFoundException(connectorId));
		return toResponse(connector);
	}

	@Transactional(readOnly = true)
	public List<ConnectorResponse> getStationConnectors(long stationId) {
		if (!stationRepository.existsById(stationId)) {
			throw new StationNotFoundException(stationId);
		}
		return connectorRepository.findByStationIdOrderById(stationId).stream()
				.map(this::toResponse)
				.toList();
	}

	@Transactional
	public ConnectorStatusResponse occupy(long connectorId) {
		int updated = connectorRepository.occupyIfAvailable(connectorId);
		if (updated == 0) {
			if (!connectorRepository.existsById(connectorId)) {
				throw new ConnectorNotFoundException(connectorId);
			}
			throw new ConnectorOccupiedException(connectorId);
		}
		log.info("connector {} occupied", connectorId);
		return new ConnectorStatusResponse(connectorId, ConnectorStatus.OCCUPIED);
	}

	// Idempotent: release is cleanup on the stop path — failing it could strand a
	// connector OCCUPIED forever, and repeating it is harmless.
	@Transactional
	public ConnectorStatusResponse release(long connectorId) {
		int updated = connectorRepository.release(connectorId);
		if (updated == 0) {
			throw new ConnectorNotFoundException(connectorId);
		}
		log.info("connector {} released", connectorId);
		return new ConnectorStatusResponse(connectorId, ConnectorStatus.AVAILABLE);
	}

	private ConnectorResponse toResponse(Connector connector) {
		Tariff tariff = connector.getTariff();
		return new ConnectorResponse(
				connector.getId(),
				connector.getStationId(),
				connector.getType(),
				connector.getPowerKw(),
				connector.getStatus(),
				new TariffResponse(tariff.getId(), tariff.getPricePerKwh(), tariff.getStartFee(),
						tariff.getCurrency()));
	}
}
