package com.chargesquare.session.wallet;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "wallets")
public class Wallet {

	@Id
	@Column(name = "user_id")
	private Long userId;

	private BigDecimal balance;

	private String currency;

	protected Wallet() {
		// for JPA
	}

	public void debit(BigDecimal amount) {
		this.balance = this.balance.subtract(amount);
	}

	public void credit(BigDecimal amount) {
		this.balance = this.balance.add(amount);
	}

	public Long getUserId() {
		return userId;
	}

	public BigDecimal getBalance() {
		return balance;
	}

	public String getCurrency() {
		return currency;
	}
}
