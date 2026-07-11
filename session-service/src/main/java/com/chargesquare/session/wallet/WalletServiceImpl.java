package com.chargesquare.session.wallet;

import com.chargesquare.session.user.UserNotFoundException;
import com.chargesquare.session.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

@Service
public class WalletServiceImpl implements WalletService {

	private static final Logger log = LoggerFactory.getLogger(WalletServiceImpl.class);

	private final WalletRepository walletRepository;
	private final UserRepository userRepository;

	public WalletServiceImpl(WalletRepository walletRepository, UserRepository userRepository) {
		this.walletRepository = walletRepository;
		this.userRepository = userRepository;
	}

	@Override
	@Transactional(readOnly = true)
	public BigDecimal getBalance(long userId) {
		// Every user row is seeded together with a wallet row; a missing wallet is a
		// broken invariant, so it surfaces as INTERNAL_ERROR — no dedicated error code.
		return walletRepository.findById(userId)
				.orElseThrow(() -> new IllegalStateException("wallet missing for user " + userId))
				.getBalance();
	}

	@Override
	@Transactional
	public BigDecimal debit(long userId, BigDecimal amount) {
		Wallet wallet = walletRepository.findById(userId)
				.orElseThrow(() -> new IllegalStateException("wallet missing for user " + userId));
		// Negative balances are allowed on debit: the energy is already physically
		// delivered, rejecting would strand the connector OCCUPIED. Debt is collected
		// instead by gating the NEXT start (policy documented in DESIGN.md).
		wallet.debit(amount);
		// Single-currency assumption: wallet currency vs tariff currency is never
		// compared (out of scope, noted as an assumption for the README).
		walletRepository.save(wallet);
		log.info("wallet debited: user {}, amount {}, balance {}", userId, amount, wallet.getBalance());
		return wallet.getBalance();
	}

	@Override
	@Transactional
	public BigDecimal credit(long userId, BigDecimal amount) {
		// Unlike debit (called with a settled session's userId), credit takes the
		// client's raw path variable — an unknown user is an expected 404 here.
		if (!userRepository.existsById(userId)) {
			throw new UserNotFoundException(userId);
		}
		Wallet wallet = walletRepository.findById(userId)
				.orElseThrow(() -> new IllegalStateException("wallet missing for user " + userId));
		wallet.credit(amount);
		walletRepository.save(wallet);
		log.info("wallet topped up: user {}, amount {}, balance {}", userId, amount, wallet.getBalance());
		return wallet.getBalance();
	}
}
