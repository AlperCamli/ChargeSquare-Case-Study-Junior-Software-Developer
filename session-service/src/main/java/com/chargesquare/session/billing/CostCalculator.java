package com.chargesquare.session.billing;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Pure cost math, no Spring: cost = energyKwh × pricePerKwh + startFee.
 */
public final class CostCalculator {

	private CostCalculator() {
	}

	public static BigDecimal calculate(BigDecimal energyKwh, BigDecimal pricePerKwh, BigDecimal startFee) {
		// Final cost is money: scale 2, HALF_UP — standard commercial rounding,
		// applied once at the end so intermediate precision is never lost.
		return energyKwh.multiply(pricePerKwh).add(startFee).setScale(2, RoundingMode.HALF_UP);
	}
}
