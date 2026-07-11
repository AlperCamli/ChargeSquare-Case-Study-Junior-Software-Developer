package com.chargesquare.session.session;

import com.chargesquare.session.event.SessionCompletedEventLogger;
import com.chargesquare.session.station.ConnectorOccupiedException;
import com.chargesquare.session.station.ConnectorSnapshot;
import com.chargesquare.session.station.ConnectorStatus;
import com.chargesquare.session.station.StationClient;
import com.chargesquare.session.user.UserNotFoundException;
import com.chargesquare.session.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

@Service
public class SessionService {

	private static final Logger log = LoggerFactory.getLogger(SessionService.class);

	private final SessionRepository sessionRepository;
	private final UserRepository userRepository;
	private final StationClient stationClient;
	private final SessionSettlementService settlementService;
	private final SessionCompletedEventLogger eventLogger;

	public SessionService(SessionRepository sessionRepository, UserRepository userRepository,
			StationClient stationClient, SessionSettlementService settlementService,
			SessionCompletedEventLogger eventLogger) {
		this.sessionRepository = sessionRepository;
		this.userRepository = userRepository;
		this.stationClient = stationClient;
		this.settlementService = settlementService;
		this.eventLogger = eventLogger;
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
			return SessionResponse.of(session);
		} catch (RuntimeException ex) {
			// We occupied the connector just above, so releasing is best-effort
			// compensation for the one failure we caused ourselves. Full
			// stuck-connector recovery is deliberately out of scope (DESIGN.md).
			releaseBestEffort(request.connectorId());
			throw ex;
		}
	}

	public SessionResponse stop(long sessionId, StopSessionRequest request) {
		if (!sessionRepository.existsById(sessionId)) {
			throw new SessionNotFoundException(sessionId);
		}

		SessionSettlementService.Settlement settlement =
				settlementService.completeAndSettle(sessionId, request.energyKwh());
		Session session = settlement.session();

		// Release runs AFTER the settlement transaction commits, deliberately outside it:
		// (1) an HTTP call inside a DB transaction would hold the connection hostage to
		// network latency; (2) if release fails, money and session state are still correct
		// and consistent — the connector is stuck OCCUPIED, which is exactly the documented
		// stuck-connector scenario (DESIGN.md).
		try {
			stationClient.release(session.getConnectorId());
		} catch (RuntimeException ex) {
			log.error("failed to release connector {} after session {} completed",
					session.getConnectorId(), sessionId, ex);
		}

		log.info("session stopped {}, charged {}", sessionId, session.getCost());
		eventLogger.logCompleted(session);
		return SessionResponse.receipt(session, settlement.walletBalanceAfter());
	}

	@Transactional(readOnly = true)
	public SessionResponse getSession(long sessionId) {
		Session session = sessionRepository.findById(sessionId)
				.orElseThrow(() -> new SessionNotFoundException(sessionId));
		return SessionResponse.of(session);
	}

	// Added for the Stage 2 ops panel: its sessions screen lists all sessions, newest first.
	@Transactional(readOnly = true)
	public List<SessionResponse> getAllSessions() {
		return sessionRepository.findAllByOrderByIdDesc().stream()
				.map(SessionResponse::of)
				.toList();
	}

	@Transactional(readOnly = true)
	public List<SessionResponse> getUserSessions(long userId) {
		if (!userRepository.existsById(userId)) {
			throw new UserNotFoundException(userId);
		}
		return sessionRepository.findByUserIdOrderById(userId).stream()
				.map(SessionResponse::of)
				.toList();
	}

	private void releaseBestEffort(long connectorId) {
		try {
			stationClient.release(connectorId);
		} catch (RuntimeException releaseFailure) {
			log.warn("could not release connector {} after failed session persist", connectorId, releaseFailure);
		}
	}
}
