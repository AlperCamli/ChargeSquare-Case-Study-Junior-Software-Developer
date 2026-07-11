package com.chargesquare.session.wallet;

import com.chargesquare.session.common.ApiException;
import org.springframework.http.HttpStatus;

import java.math.BigDecimal;

public class InsufficientBalanceException extends ApiException {

	public InsufficientBalanceException(long userId, BigDecimal balance) {
		super(HttpStatus.CONFLICT, "INSUFFICIENT_BALANCE",
				"Wallet balance for user " + userId + " is " + balance
						+ ": you need to pay your debt from the previous session before starting a new session");
	}
}
