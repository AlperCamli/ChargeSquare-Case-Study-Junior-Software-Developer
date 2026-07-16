package com.chargesquare.station;

import com.chargesquare.station.common.ErrorResponse;
import com.chargesquare.station.connector.ConnectorResponse;
import com.chargesquare.station.connector.ConnectorStatus;
import com.chargesquare.station.connector.ConnectorStatusResponse;
import com.chargesquare.station.station.StationResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Drives the full HTTP API against real Postgres (Testcontainers) with the
 * Flyway schema and canonical seed applied.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class StationApiIntegrationTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@DynamicPropertySource
	static void jwtSecret(DynamicPropertyRegistry registry) {
		registry.add("security.jwt.secret", () -> TestTokens.SECRET);
		registerTariffProperties(registry);
	}

	private static void registerTariffProperties(DynamicPropertyRegistry registry) {
		// Deliberately differ from the documented local values so this context proves
		// the seed tariff is sourced from configuration rather than hardcoded SQL.
		registry.add("TARIFF_5_PRICE_PER_KWH", () -> "9.25");
		registry.add("TARIFF_5_START_FEE", () -> "1.75");
		registry.add("TARIFF_5_CURRENCY", () -> "EUR");
		registry.add("TARIFF_6_PRICE_PER_KWH", () -> "5.75");
		registry.add("TARIFF_6_START_FEE", () -> "0.00");
		registry.add("TARIFF_6_CURRENCY", () -> "TRY");
	}

	@Autowired
	private TestRestTemplate restTemplate;

	@BeforeEach
	void authenticateAsAdmin() {
		// These tests cover domain logic, not auth, so every request runs as ADMIN.
		restTemplate.getRestTemplate().setInterceptors(List.of((request, body, execution) -> {
			request.getHeaders().setBearerAuth(TestTokens.admin());
			return execution.execute(request, body);
		}));
	}

	@Test
	void getConnector_returnsConfiguredSeedTariff() {
		ResponseEntity<ConnectorResponse> response =
				restTemplate.getForEntity("/connectors/10", ConnectorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		ConnectorResponse body = response.getBody();
		assertThat(body).isNotNull();
		assertThat(body.connectorId()).isEqualTo(10L);
		assertThat(body.stationId()).isEqualTo(1L);
		assertThat(body.type()).isEqualTo("CCS2-DC");
		assertThat(body.powerKw()).isEqualByComparingTo("60");
		assertThat(body.status()).isEqualTo(ConnectorStatus.AVAILABLE);
		assertThat(body.tariff().tariffId()).isEqualTo(5L);
		assertThat(body.tariff().pricePerKwh()).isEqualByComparingTo("9.25");
		assertThat(body.tariff().startFee()).isEqualByComparingTo("1.75");
		assertThat(body.tariff().currency()).isEqualTo("EUR");
	}

	@Test
	void getUnknownConnector_returnsConnectorNotFound() {
		ResponseEntity<ErrorResponse> response =
				restTemplate.getForEntity("/connectors/999", ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("CONNECTOR_NOT_FOUND");
	}

	// type-mismatch mapping: a non-numeric path id is client error, not a raw 500
	@Test
	void getConnector_nonNumericId_validationError() {
		ResponseEntity<ErrorResponse> response =
				restTemplate.getForEntity("/connectors/abc", ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("VALIDATION_ERROR");
	}

	// wrong HTTP method on an existing path is 405 with the standard body, not a raw 500
	@Test
	void deleteConnector_methodNotAllowed() {
		ResponseEntity<ErrorResponse> response =
				restTemplate.exchange("/connectors/10", HttpMethod.DELETE, null, ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("METHOD_NOT_ALLOWED");
	}

	@Test
	void occupyRelease_lifecycleGuardsAndIdempotentRelease() {
		ResponseEntity<ConnectorStatusResponse> occupied =
				restTemplate.postForEntity("/connectors/10/occupy", null, ConnectorStatusResponse.class);
		assertThat(occupied.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(occupied.getBody()).isNotNull();
		assertThat(occupied.getBody().status()).isEqualTo(ConnectorStatus.OCCUPIED);

		ResponseEntity<ErrorResponse> conflict =
				restTemplate.postForEntity("/connectors/10/occupy", null, ErrorResponse.class);
		assertThat(conflict.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(conflict.getBody()).isNotNull();
		assertThat(conflict.getBody().error()).isEqualTo("CONNECTOR_OCCUPIED");

		ResponseEntity<ConnectorStatusResponse> released =
				restTemplate.postForEntity("/connectors/10/release", null, ConnectorStatusResponse.class);
		assertThat(released.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(released.getBody()).isNotNull();
		assertThat(released.getBody().status()).isEqualTo(ConnectorStatus.AVAILABLE);

		// releasing an already-AVAILABLE connector is idempotent
		ResponseEntity<ConnectorStatusResponse> releasedAgain =
				restTemplate.postForEntity("/connectors/10/release", null, ConnectorStatusResponse.class);
		assertThat(releasedAgain.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(releasedAgain.getBody()).isNotNull();
		assertThat(releasedAgain.getBody().status()).isEqualTo(ConnectorStatus.AVAILABLE);
	}

	// GET /stations backs the panel's station list (Stage 2 panel v2).
	@Test
	void getStations_returnsBothSeededStationsWithConnectorCounts() {
		ResponseEntity<StationResponse[]> response =
				restTemplate.getForEntity("/stations", StationResponse[].class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		StationResponse[] stations = response.getBody();
		assertThat(stations).hasSize(2);
		assertThat(stations[0]).isEqualTo(new StationResponse(1L, "Kadıköy Hub", 2));
		assertThat(stations[1]).isEqualTo(new StationResponse(2L, "Ataşehir Depot", 2));
	}

	@Test
	void getStationConnectors_returnsSeededConnectorsAndStationNotFound() {
		ResponseEntity<ConnectorResponse[]> response =
				restTemplate.getForEntity("/stations/1/connectors", ConnectorResponse[].class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).hasSize(2);

		ResponseEntity<ErrorResponse> unknown =
				restTemplate.getForEntity("/stations/999/connectors", ErrorResponse.class);
		assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(unknown.getBody()).isNotNull();
		assertThat(unknown.getBody().error()).isEqualTo("STATION_NOT_FOUND");
	}
}
