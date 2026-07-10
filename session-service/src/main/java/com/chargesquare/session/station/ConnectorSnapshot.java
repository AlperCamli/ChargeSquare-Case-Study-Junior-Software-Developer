package com.chargesquare.session.station;

import java.math.BigDecimal;

/** Subset of station-service's connector response; fields we don't need are ignored. */
public record ConnectorSnapshot(Long connectorId, ConnectorStatus status, TariffSnapshot tariff) {

	public record TariffSnapshot(BigDecimal pricePerKwh, BigDecimal startFee, String currency) {
	}
}
