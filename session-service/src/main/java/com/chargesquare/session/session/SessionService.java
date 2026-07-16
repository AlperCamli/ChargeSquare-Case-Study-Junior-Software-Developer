package com.chargesquare.session.session;

import com.chargesquare.session.event.SessionCompletedEventLogger;
import com.chargesquare.session.station.ConnectorOccupiedException;
import com.chargesquare.session.station.ConnectorSnapshot;
import com.chargesquare.session.station.ConnectorStatus;
import com.chargesquare.session.station.StationClient;
import com.chargesquare.session.user.UserNotFoundException;
import com.chargesquare.session.user.UserRepository;
import com.chargesquare.session.wallet.InsufficientBalanceException;
import com.chargesquare.session.wallet.WalletService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Service
public class SessionService {

	private static final Logger log = LoggerFactory.getLogger(SessionService.class);

	private final SessionRepository sessionRepository;
	private final UserRepository userRepository;
	private final StationClient stationClient;
	private final WalletService walletService;
	private final SessionSettlementService settlementService;
	private final SessionReleaseService releaseService;
	private final SessionCompletedEventLogger eventLogger;

	public SessionService(SessionRepository sessionRepository, UserRepository userRepository,
			StationClient stationClient, WalletService walletService,
			SessionSettlementService settlementService, SessionReleaseService releaseService,
			SessionCompletedEventLogger eventLogger) {
		this.sessionRepository = sessionRepository;
		this.userRepository = userRepository;
		this.stationClient = stationClient;
		this.walletService = walletService;
		this.settlementService = settlementService;
		this.releaseService = releaseService;
		this.eventLogger = eventLogger;
	}

	public SessionResponse start(StartSessionRequest request) {
		if (!userRepository.existsById(request.userId())) {
			throw new UserNotFoundException(request.userId());
		}

		// One active session per user: a second start is rejected before any
		// station call, so the connector is never touched. Plain read, same
		// best-effort stance as the debt gate below.
		if (sessionRepository.existsByUserIdAndStatus(request.userId(), SessionStatus.ACTIVE)) {
			throw new SessionAlreadyActiveException(request.userId());
		}

		// Debt gate: a strictly negative balance blocks new starts until the wallet
		// is topped up (zero may start). Checked before any station call so a
		// rejected start never touches the connector. Plain read, not serialized
		// against a racing stop — best-effort by design (DESIGN.md).
		BigDecimal balance = walletService.getBalance(request.userId());
		if (balance.signum() < 0) {
			throw new InsufficientBalanceException(request.userId(), balance);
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

	public SessionResponse stop(long sessionId, StopSessionRequest request, String idempotencyKey) {
		validateIdempotencyKey(idempotencyKey);
		if (!sessionRepository.existsById(sessionId)) {
			throw new SessionNotFoundException(sessionId);
		}

		SessionSettlementService.Settlement settlement;
		try {
			settlement = settlementService.completeAndSettle(sessionId, request.energyKwh(), idempotencyKey);
		} catch (SessionNotActiveException notActive) {
			// The conditional UPDATE matched no ACTIVE row. If the session completed
			// under the SAME key, this is a retry of a stop that already succeeded —
			// return the stored receipt instead of the 409. This also covers the race
			// path: the loser's UPDATE only returns 0 rows after the winner committed,
			// so the stored key is already visible here.
			return repairPendingReleaseAndReplay(sessionId, idempotencyKey).orElseThrow(() -> notActive);
		} catch (DataIntegrityViolationException duplicateKey) {
			// The partial unique index rejected the key: it was already used by a
			// DIFFERENT session, so this is client misuse, not a lost response.
			throw new InvalidIdempotencyKeyException("Idempotency-Key already used by another session");
		}
		Session session = settlement.session();

		log.info("session stopped {}, charged {}", sessionId, session.getCost());
		eventLogger.logCompleted(session);

		// Release runs after settlement commits, isolating the billing transaction from
		// network failure. The cleanup service uses its own short transaction and row
		// lock; failure returns 503 and a later stop retries the pending cleanup.
		releaseConnector(session);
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

	private void validateIdempotencyKey(String idempotencyKey) {
		if (idempotencyKey != null && (idempotencyKey.isBlank() || idempotencyKey.length() > 100)) {
			throw new InvalidIdempotencyKeyException("Idempotency-Key must be non-blank and at most 100 characters");
		}
	}

	// A retry of a completed stop first repairs any pending connector cleanup. A
	// matching key then receives the original receipt; a missing/different key still
	// gets SESSION_NOT_ACTIVE after cleanup, preserving the ordinary stop-twice guard.
	private Optional<SessionResponse> repairPendingReleaseAndReplay(long sessionId, String idempotencyKey) {
		Optional<Session> completed = sessionRepository.findById(sessionId)
				.filter(session -> session.getStatus() == SessionStatus.COMPLETED);
		if (completed.isEmpty()) {
			return Optional.empty();
		}

		Session session = completed.get();
		if (session.isConnectorReleasePending()) {
			releaseConnector(session);
		}
		if (idempotencyKey == null || !idempotencyKey.equals(session.getIdempotencyKey())) {
			return Optional.empty();
		}

		log.info("idempotent replay: session {}", sessionId);
		return Optional.of(SessionResponse.receipt(session, session.getWalletBalanceAfter()));
	}

	private void releaseConnector(Session session) {
		try {
			releaseService.releaseIfPending(session.getId());
		} catch (RuntimeException ex) {
			log.error("failed to release connector {} after session {} completed; cleanup remains pending",
					session.getConnectorId(), session.getId(), ex);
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
}
