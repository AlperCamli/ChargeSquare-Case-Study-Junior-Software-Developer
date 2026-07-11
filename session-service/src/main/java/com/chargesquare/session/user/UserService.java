package com.chargesquare.session.user;

import com.chargesquare.session.wallet.Wallet;
import com.chargesquare.session.wallet.WalletRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class UserService {

	private final UserRepository userRepository;
	private final WalletRepository walletRepository;

	public UserService(UserRepository userRepository, WalletRepository walletRepository) {
		this.userRepository = userRepository;
		this.walletRepository = walletRepository;
	}

	@Transactional(readOnly = true)
	public List<UserResponse> listUsers() {
		Map<Long, Wallet> wallets = walletRepository.findAll().stream()
				.collect(Collectors.toMap(Wallet::getUserId, Function.identity()));
		return userRepository.findAllByOrderById().stream()
				.map(user -> {
					Wallet wallet = wallets.get(user.getId());
					if (wallet == null) {
						// Every user is seeded with a wallet; a missing one is a broken
						// invariant, not an expected error case.
						throw new IllegalStateException("wallet missing for user " + user.getId());
					}
					return new UserResponse(user.getId(), user.getName(), wallet.getBalance(),
							wallet.getCurrency());
				})
				.toList();
	}
}
