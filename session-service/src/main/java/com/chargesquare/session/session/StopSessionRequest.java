package com.chargesquare.session.session;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record StopSessionRequest(
		// required, > 0, at most 3 decimals (matches the NUMERIC(10,3) column)
		@NotNull @Positive @Digits(integer = 7, fraction = 3) BigDecimal energyKwh) {
}
