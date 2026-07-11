package com.chargesquare.session.wallet;

import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;

public record TopUpRequest(
		// required, > 0, at most 2 decimals (matches the NUMERIC(10,2) column)
		@NotNull @Positive @Digits(integer = 8, fraction = 2) BigDecimal amount) {
}
