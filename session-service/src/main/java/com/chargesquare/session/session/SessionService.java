package com.chargesquare.session.session;

import com.chargesquare.session.station.ConnectorOccupiedException;
import com.chargesquare.session.station.ConnectorSnapshot;
import com.chargesquare.session.station.ConnectorStatus;
import com.chargesquare.session.station.StationClient;
import com.chargesquare.session.user.UserNotFoundException;
import com.chargesquare.session.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.Instant;

@Service
public class SessionService {

	private static final Logger log = LoggerFactory.getLogger(SessionService.class);

	private final SessionRepository sessionRepository;
	private final UserRepository userRepository;
	private final StationClient stationClient;

	public SessionService(SessionRepository sessionRepository, UserRepository userRepository,
			StationClient stationClient) {
		this.sessionRepository = sessionRepository;
		this.userRepository = userRepository;
		this.stationClient = stationClient;
	}

	public SessionResponse start(StartSessionRequest request) {
		if (!userRepository.existsById(request.userId())) {
			throw new UserNotFoundException(request.userId());
		}

		ConnectorSnapshot connector = stationClient.getConnector(request.connectorId());
		if (connector.status() != ConnectorStatus.AVAILABLE) {
			throw new ConnectorOccupiedException(request.connectorId());
		}

		stationClient.occupy(request.connectorId());
		try {
			Session session = sessionRepository.save(new Session(
					request.userId(),
					request.connectorId(),
					Instant.now(),
					connector.tariff().pricePerKwh(),
					connector.tariff().startFee(),
					connector.tariff().currency()));
			log.info("session started {}", session.getId());
			return toResponse(session);
		} catch (RuntimeException ex) {
			// We occupied the connector just above, so releasing is best-effort
			// compensation for the one failure we caused ourselves. Full
			// stuck-connector recovery is deliberately out of scope (DESIGN.md).
			releaseBestEffort(request.connectorId());
			throw ex;
		}
	}

	private void releaseBestEffort(long connectorId) {
		try {
			stationClient.release(connectorId);
		} catch (RuntimeException releaseFailure) {
			log.warn("could not release connector {} after failed session persist", connectorId, releaseFailure);
		}
	}

	private SessionResponse toResponse(Session session) {
		return new SessionResponse(
				session.getId(),
				session.getUserId(),
				session.getConnectorId(),
				session.getStatus(),
				session.getStartedAt(),
				new SessionResponse.TariffSnapshotResponse(
						session.getTariffPricePerKwh(),
						session.getTariffStartFee(),
						session.getTariffCurrency()));
	}
}
