package com.chargesquare.session.session;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Unified response for start, stop and reads: absent fields are omitted, so an
 * ACTIVE session simply has no endedAt/energyKwh/cost.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record SessionResponse(
		Long sessionId,
		Long userId,
		Long connectorId,
		SessionStatus status,
		Instant startedAt,
		Instant endedAt,
		BigDecimal energyKwh,
		BigDecimal cost,
		String currency,
		BigDecimal walletBalanceAfter,
		TariffSnapshotResponse tariffSnapshot) {

	public record TariffSnapshotResponse(BigDecimal pricePerKwh, BigDecimal startFee, String currency) {
	}

	public static SessionResponse of(Session session) {
		return new SessionResponse(session.getId(), session.getUserId(), session.getConnectorId(),
				session.getStatus(), session.getStartedAt(), session.getEndedAt(), session.getEnergyKwh(),
				session.getCost(), null, null,
				new TariffSnapshotResponse(session.getTariffPricePerKwh(), session.getTariffStartFee(),
						session.getTariffCurrency()));
	}

	// walletBalanceAfter appears only here: it is a settlement receipt figure,
	// not session state, so the read endpoints never return it.
	public static SessionResponse receipt(Session session, BigDecimal walletBalanceAfter) {
		return new SessionResponse(session.getId(), null, null, session.getStatus(), session.getStartedAt(),
				session.getEndedAt(), session.getEnergyKwh(), session.getCost(), session.getTariffCurrency(),
				walletBalanceAfter, null);
	}
}
