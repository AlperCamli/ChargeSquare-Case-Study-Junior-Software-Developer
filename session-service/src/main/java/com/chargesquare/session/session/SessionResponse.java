package com.chargesquare.session.session;

import java.math.BigDecimal;
import java.time.Instant;

public record SessionResponse(
		Long sessionId,
		Long userId,
		Long connectorId,
		SessionStatus status,
		Instant startedAt,
		TariffSnapshotResponse tariffSnapshot) {

	public record TariffSnapshotResponse(BigDecimal pricePerKwh, BigDecimal startFee, String currency) {
	}
}
