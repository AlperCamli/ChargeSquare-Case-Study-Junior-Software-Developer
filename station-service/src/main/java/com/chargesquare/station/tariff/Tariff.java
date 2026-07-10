package com.chargesquare.station.tariff;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "tariffs")
public class Tariff {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "price_per_kwh")
	private BigDecimal pricePerKwh;

	@Column(name = "start_fee")
	private BigDecimal startFee;

	private String currency;

	protected Tariff() {
		// for JPA
	}

	public Long getId() {
		return id;
	}

	public BigDecimal getPricePerKwh() {
		return pricePerKwh;
	}

	public BigDecimal getStartFee() {
		return startFee;
	}

	public String getCurrency() {
		return currency;
	}
}
