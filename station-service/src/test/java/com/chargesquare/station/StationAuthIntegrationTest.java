package com.chargesquare.station;

import com.chargesquare.station.common.ErrorResponse;
import com.chargesquare.station.connector.ConnectorStatus;
import com.chargesquare.station.connector.ConnectorStatusResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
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
 * Auth matrix for station-service: 401 without a token, 401 on an expired
 * token, and ADMIN-only enforcement on the internal occupy/release path.
 * Domain behavior itself is covered by StationApiIntegrationTest.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class StationAuthIntegrationTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@DynamicPropertySource
	static void jwtSecret(DynamicPropertyRegistry registry) {
		registry.add("security.jwt.secret", () -> TestTokens.SECRET);
		registry.add("TARIFF_5_PRICE_PER_KWH", () -> "8.50");
		registry.add("TARIFF_5_START_FEE", () -> "2.00");
		registry.add("TARIFF_5_CURRENCY", () -> "TRY");
		registry.add("TARIFF_6_PRICE_PER_KWH", () -> "5.75");
		registry.add("TARIFF_6_START_FEE", () -> "0.00");
		registry.add("TARIFF_6_CURRENCY", () -> "TRY");
	}

	@Autowired
	private TestRestTemplate restTemplate;

	@BeforeEach
	void stripDefaultAuth() {
		// guard against a context-cached TestRestTemplate carrying another class's admin interceptor
		restTemplate.getRestTemplate().setInterceptors(List.of());
	}

	@Test
	void getConnector_noToken_unauthorized() {
		ResponseEntity<ErrorResponse> response =
				restTemplate.getForEntity("/connectors/10", ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("UNAUTHORIZED");
	}

	@Test
	void getConnector_expiredToken_unauthorized() {
		ResponseEntity<ErrorResponse> response = restTemplate.exchange(
				"/connectors/10", HttpMethod.GET, withBearer(TestTokens.expiredAdmin()), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("UNAUTHORIZED");
	}

	@Test
	void occupy_viewerToken_forbidden() {
		ResponseEntity<ErrorResponse> response = restTemplate.exchange(
				"/connectors/10/occupy", HttpMethod.POST, withBearer(TestTokens.viewer()), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("FORBIDDEN");
	}

	@Test
	void occupyAndRelease_adminToken_ok() {
		ResponseEntity<ConnectorStatusResponse> occupied = restTemplate.exchange(
				"/connectors/10/occupy", HttpMethod.POST, withBearer(TestTokens.admin()),
				ConnectorStatusResponse.class);
		assertThat(occupied.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(occupied.getBody()).isNotNull();
		assertThat(occupied.getBody().status()).isEqualTo(ConnectorStatus.OCCUPIED);

		// release again so this test leaves the seed state unchanged
		ResponseEntity<ConnectorStatusResponse> released = restTemplate.exchange(
				"/connectors/10/release", HttpMethod.POST, withBearer(TestTokens.admin()),
				ConnectorStatusResponse.class);
		assertThat(released.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(released.getBody()).isNotNull();
		assertThat(released.getBody().status()).isEqualTo(ConnectorStatus.AVAILABLE);
	}

	private HttpEntity<Void> withBearer(String token) {
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(token);
		return new HttpEntity<>(headers);
	}
}
