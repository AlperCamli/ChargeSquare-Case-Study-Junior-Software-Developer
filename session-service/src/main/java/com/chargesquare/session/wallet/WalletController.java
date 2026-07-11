package com.chargesquare.session.wallet;

import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.math.BigDecimal;

@RestController
public class WalletController {

	private final WalletService walletService;

	public WalletController(WalletService walletService) {
		this.walletService = walletService;
	}

	@PostMapping("/users/{userId}/wallet/topup")
	public TopUpResponse topUp(@PathVariable long userId, @Valid @RequestBody TopUpRequest request) {
		BigDecimal balance = walletService.credit(userId, request.amount());
		return new TopUpResponse(userId, balance);
	}
}
