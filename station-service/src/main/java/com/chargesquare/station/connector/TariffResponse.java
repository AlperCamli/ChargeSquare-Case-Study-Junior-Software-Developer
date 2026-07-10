package com.chargesquare.station.connector;

import java.math.BigDecimal;

public record TariffResponse(
		Long tariffId,
		BigDecimal pricePerKwh,
		BigDecimal startFee,
		String currency) {
}
