package com.chargesquare.station.connector;

import java.math.BigDecimal;

public record ConnectorResponse(
		Long connectorId,
		Long stationId,
		String type,
		BigDecimal powerKw,
		ConnectorStatus status,
		TariffResponse tariff) {
}
