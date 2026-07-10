package com.chargesquare.session.wallet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class WalletServiceImpl implements WalletService {

	private static final Logger log = LoggerFactory.getLogger(WalletServiceImpl.class);

	private final WalletRepository walletRepository;

	public WalletServiceImpl(WalletRepository walletRepository) {
		this.walletRepository = walletRepository;
	}

	@Override
	@Transactional
	public BigDecimal debit(long userId, BigDecimal amount) {
		// Every user row is seeded together with a wallet row; a missing wallet is a
		// broken invariant, so it surfaces as INTERNAL_ERROR — no dedicated error code.
		Wallet wallet = walletRepository.findById(userId)
				.orElseThrow(() -> new IllegalStateException("wallet missing for user " + userId));
		// Negative balances are allowed: the energy is already physically delivered,
		// rejecting would strand the connector OCCUPIED (policy documented in DESIGN.md).
		wallet.debit(amount);
		// Single-currency assumption: wallet currency vs tariff currency is never
		// compared (out of scope, noted as an assumption for the README).
		walletRepository.save(wallet);
		log.info("wallet debited: user {}, amount {}, balance {}", userId, amount, wallet.getBalance());
		return wallet.getBalance();
	}
}
