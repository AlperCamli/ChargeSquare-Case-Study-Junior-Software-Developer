package com.chargesquare.session.session;

import com.chargesquare.session.billing.CostCalculator;
import com.chargesquare.session.wallet.WalletService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;

/**
 * The transactional core of the stop flow. Separate bean so the @Transactional
 * boundary is a real proxy call (a this-call from SessionService.stop would
 * silently skip the transaction).
 */
@Service
public class SessionSettlementService {

	private final SessionRepository sessionRepository;
	private final WalletService walletService;

	public SessionSettlementService(SessionRepository sessionRepository, WalletService walletService) {
		this.sessionRepository = sessionRepository;
		this.walletService = walletService;
	}

	@Transactional
	public Settlement completeAndSettle(long sessionId, BigDecimal energyKwh, String idempotencyKey) {
		int updated = sessionRepository.completeIfActive(sessionId);
		if (updated == 0) {
			throw new SessionNotActiveException(sessionId);
		}
		Session session = sessionRepository.findById(sessionId).orElseThrow();
		// Cost comes from the tariff snapshot taken at start — never re-read
		// from Station Service for pricing.
		BigDecimal cost = CostCalculator.calculate(energyKwh, session.getTariffPricePerKwh(),
				session.getTariffStartFee());
		// Truncated to Postgres timestamptz precision (micros), so a stored-receipt
		// replay serializes identically to this original response.
		session.complete(Instant.now().truncatedTo(ChronoUnit.MICROS), energyKwh, cost);
		// Same transaction as the completion, so completion + debit are atomic:
		// no charge without a completed session and vice versa.
		BigDecimal walletBalanceAfter = walletService.debit(session.getUserId(), cost);
		session.recordSettlement(idempotencyKey, walletBalanceAfter);
		// Explicit flush so a duplicate idempotency_key hits its unique index here,
		// as a translated DataIntegrityViolationException the caller can map to 400
		// — a commit-time flush would surface as an untranslated wrapper instead.
		sessionRepository.flush();
		return new Settlement(session, walletBalanceAfter);
	}

	public record Settlement(Session session, BigDecimal walletBalanceAfter) {
	}
}
