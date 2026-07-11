package com.chargesquare.session.wallet;

import java.math.BigDecimal;

/**
 * Interface exists so a later stretch step can swap in an HTTP client if the
 * wallet is split into its own service — do not build that now.
 */
public interface WalletService {

	BigDecimal getBalance(long userId);

	BigDecimal debit(long userId, BigDecimal amount);

	BigDecimal credit(long userId, BigDecimal amount);
}
