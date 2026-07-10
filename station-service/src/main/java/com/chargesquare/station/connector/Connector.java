package com.chargesquare.station.connector;

import com.chargesquare.station.tariff.Tariff;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

@Entity
@Table(name = "connectors")
public class Connector {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "station_id")
	private Long stationId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "tariff_id")
	private Tariff tariff;

	private String type;

	@Column(name = "power_kw")
	private BigDecimal powerKw;

	@Enumerated(EnumType.STRING)
	private ConnectorStatus status;

	protected Connector() {
		// for JPA
	}

	public Long getId() {
		return id;
	}

	public Long getStationId() {
		return stationId;
	}

	public Tariff getTariff() {
		return tariff;
	}

	public String getType() {
		return type;
	}

	public BigDecimal getPowerKw() {
		return powerKw;
	}

	public ConnectorStatus getStatus() {
		return status;
	}
}
