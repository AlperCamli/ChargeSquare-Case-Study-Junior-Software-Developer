package com.chargesquare.session.session;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "sessions")
public class Session {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "user_id")
	private Long userId;

	@Column(name = "connector_id")
	private Long connectorId;

	@Enumerated(EnumType.STRING)
	private SessionStatus status;

	@Column(name = "started_at")
	private Instant startedAt;

	@Column(name = "ended_at")
	private Instant endedAt;

	@Column(name = "energy_kwh")
	private BigDecimal energyKwh;

	private BigDecimal cost;

	@Column(name = "tariff_price_per_kwh")
	private BigDecimal tariffPricePerKwh;

	@Column(name = "tariff_start_fee")
	private BigDecimal tariffStartFee;

	@Column(name = "tariff_currency")
	private String tariffCurrency;

	@Column(name = "idempotency_key")
	private String idempotencyKey;

	@Column(name = "wallet_balance_after")
	private BigDecimal walletBalanceAfter;

	@Column(name = "connector_release_pending", nullable = false)
	private boolean connectorReleasePending;

	protected Session() {
		// for JPA
	}

	public Session(Long userId, Long connectorId, Instant startedAt, BigDecimal tariffPricePerKwh,
			BigDecimal tariffStartFee, String tariffCurrency) {
		this.userId = userId;
		this.connectorId = connectorId;
		this.status = SessionStatus.ACTIVE;
		this.startedAt = startedAt;
		this.tariffPricePerKwh = tariffPricePerKwh;
		this.tariffStartFee = tariffStartFee;
		this.tariffCurrency = tariffCurrency;
	}

	// Records the settlement details. The race-safe ACTIVE→COMPLETED flip happens
	// via SessionRepository.completeIfActive; this mirrors it on the entity.
	public void complete(Instant endedAt, BigDecimal energyKwh, BigDecimal cost) {
		this.status = SessionStatus.COMPLETED;
		this.endedAt = endedAt;
		this.energyKwh = energyKwh;
		this.cost = cost;
	}

	// Stored so a retried stop carrying the same key can be answered with the
	// original receipt without re-reading the wallet (which may have moved since).
	public void recordSettlement(String idempotencyKey, BigDecimal walletBalanceAfter) {
		this.idempotencyKey = idempotencyKey;
		this.walletBalanceAfter = walletBalanceAfter;
		this.connectorReleasePending = true;
	}

	public Long getId() {
		return id;
	}

	public Long getUserId() {
		return userId;
	}

	public Long getConnectorId() {
		return connectorId;
	}

	public SessionStatus getStatus() {
		return status;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getEndedAt() {
		return endedAt;
	}

	public BigDecimal getEnergyKwh() {
		return energyKwh;
	}

	public BigDecimal getCost() {
		return cost;
	}

	public BigDecimal getTariffPricePerKwh() {
		return tariffPricePerKwh;
	}

	public BigDecimal getTariffStartFee() {
		return tariffStartFee;
	}

	public String getTariffCurrency() {
		return tariffCurrency;
	}

	public String getIdempotencyKey() {
		return idempotencyKey;
	}

	public BigDecimal getWalletBalanceAfter() {
		return walletBalanceAfter;
	}

	public boolean isConnectorReleasePending() {
		return connectorReleasePending;
	}

	public void markConnectorReleased() {
		this.connectorReleasePending = false;
	}
}
