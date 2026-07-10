package com.chargesquare.session.billing;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class CostCalculatorTest {

	// The canonical worked example: 12.5 kWh on tariff 5 (8.50/kWh + 2.00 start fee).
	@Test
	void canonicalWorkedExample() {
		BigDecimal cost = CostCalculator.calculate(
				new BigDecimal("12.5"), new BigDecimal("8.50"), new BigDecimal("2.00"));

		// isEqualTo (not compareTo) also proves the scale is exactly 2
		assertThat(cost).isEqualTo(new BigDecimal("108.25"));
	}

	// 1.005 is not representable as a double (it stores as 1.00499999...), so
	// naive double math would round DOWN to 1.00; exact BigDecimal HALF_UP gives 1.01.
	@Test
	void roundsHalfUpAtTwoDecimals() {
		BigDecimal cost = CostCalculator.calculate(
				new BigDecimal("1.005"), new BigDecimal("1.00"), new BigDecimal("0"));

		assertThat(cost).isEqualTo(new BigDecimal("1.01"));
	}

	// Tariff 6 numbers: zero start fee.
	@Test
	void zeroStartFee() {
		BigDecimal cost = CostCalculator.calculate(
				new BigDecimal("10"), new BigDecimal("5.75"), new BigDecimal("0.00"));

		assertThat(cost).isEqualTo(new BigDecimal("57.50"));
	}
}
