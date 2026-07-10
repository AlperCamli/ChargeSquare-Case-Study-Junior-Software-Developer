package com.chargesquare.session;

import com.chargesquare.session.common.ErrorResponse;
import com.chargesquare.session.session.Session;
import com.chargesquare.session.session.SessionRepository;
import com.chargesquare.session.session.SessionResponse;
import com.chargesquare.session.session.SessionStatus;
import com.chargesquare.session.session.StartSessionRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.client.MockServerRestClientCustomizer;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.web.client.MockRestServiceServer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Drives POST /sessions against real Postgres (Testcontainers). Station-service
 * HTTP calls go through the real RestClient but are answered by a
 * MockRestServiceServer bound to the client's builder, so error translation
 * (404/409/transport failure) is exercised for real.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class SessionStartIntegrationTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@TestConfiguration(proxyBeanMethods = false)
	static class StationStubConfig {

		@Bean
		MockServerRestClientCustomizer mockServerRestClientCustomizer() {
			return new MockServerRestClientCustomizer();
		}
	}

	private static final String CONNECTOR_10_URL = "http://localhost:8081/connectors/10";
	private static final String OCCUPY_10_URL = "http://localhost:8081/connectors/10/occupy";
	private static final String CONNECTOR_999_URL = "http://localhost:8081/connectors/999";

	private static final String CONNECTOR_10_AVAILABLE_JSON = """
			{"connectorId":10,"stationId":1,"type":"CCS2-DC","powerKw":60.0,"status":"AVAILABLE",
			 "tariff":{"tariffId":5,"pricePerKwh":8.50,"startFee":2.00,"currency":"TRY"}}""";
	private static final String CONNECTOR_10_OCCUPIED_JSON = CONNECTOR_10_AVAILABLE_JSON
			.replace("\"status\":\"AVAILABLE\"", "\"status\":\"OCCUPIED\"");

	@Autowired
	private TestRestTemplate restTemplate;

	@Autowired
	private SessionRepository sessionRepository;

	@Autowired
	private MockServerRestClientCustomizer stationCustomizer;

	private MockRestServiceServer stationServer;

	@BeforeEach
	void setUp() {
		stationServer = stationCustomizer.getServer();
	}

	@AfterEach
	void tearDown() {
		stationServer.verify();
		stationServer.reset();
	}

	@Test
	void startSession_persistsActiveSessionWithTariffSnapshot() {
		stationServer.expect(requestTo(CONNECTOR_10_URL)).andExpect(method(HttpMethod.GET))
				.andRespond(withSuccess(CONNECTOR_10_AVAILABLE_JSON, MediaType.APPLICATION_JSON));
		stationServer.expect(requestTo(OCCUPY_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"OCCUPIED\"}", MediaType.APPLICATION_JSON));

		ResponseEntity<SessionResponse> response =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 10L), SessionResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		SessionResponse body = response.getBody();
		assertThat(body).isNotNull();
		assertThat(body.sessionId()).isEqualTo(100L);
		assertThat(body.userId()).isEqualTo(7L);
		assertThat(body.connectorId()).isEqualTo(10L);
		assertThat(body.status()).isEqualTo(SessionStatus.ACTIVE);
		assertThat(body.startedAt()).isNotNull();
		assertThat(body.tariffSnapshot().pricePerKwh()).isEqualByComparingTo("8.50");
		assertThat(body.tariffSnapshot().startFee()).isEqualByComparingTo("2.00");
		assertThat(body.tariffSnapshot().currency()).isEqualTo("TRY");

		Session saved = sessionRepository.findById(100L).orElseThrow();
		assertThat(saved.getStatus()).isEqualTo(SessionStatus.ACTIVE);
		assertThat(saved.getStartedAt()).isNotNull();
		assertThat(saved.getEndedAt()).isNull();
		assertThat(saved.getEnergyKwh()).isNull();
		assertThat(saved.getCost()).isNull();
		assertThat(saved.getTariffPricePerKwh()).isEqualByComparingTo("8.50");
		assertThat(saved.getTariffStartFee()).isEqualByComparingTo("2.00");
		assertThat(saved.getTariffCurrency()).isEqualTo("TRY");
	}

	@Test
	void startSession_connectorAlreadyOccupied_conflictAndNoOccupyCall() {
		long sessionsBefore = sessionRepository.count();
		stationServer.expect(requestTo(CONNECTOR_10_URL)).andExpect(method(HttpMethod.GET))
				.andRespond(withSuccess(CONNECTOR_10_OCCUPIED_JSON, MediaType.APPLICATION_JSON));

		ResponseEntity<ErrorResponse> response =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 10L), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("CONNECTOR_OCCUPIED");
		assertThat(sessionRepository.count()).isEqualTo(sessionsBefore);
	}

	@Test
	void startSession_unknownConnector_notFoundAndNoSessionRow() {
		long sessionsBefore = sessionRepository.count();
		stationServer.expect(requestTo(CONNECTOR_999_URL)).andExpect(method(HttpMethod.GET))
				.andRespond(withStatus(HttpStatus.NOT_FOUND)
						.contentType(MediaType.APPLICATION_JSON)
						.body("{\"error\":\"CONNECTOR_NOT_FOUND\",\"message\":\"Connector 999 not found\"}"));

		ResponseEntity<ErrorResponse> response =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 999L), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("CONNECTOR_NOT_FOUND");
		assertThat(sessionRepository.count()).isEqualTo(sessionsBefore);
	}

	@Test
	void startSession_missingUserId_validationErrorAndNoStationCall() {
		long sessionsBefore = sessionRepository.count();
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);

		ResponseEntity<ErrorResponse> response = restTemplate.postForEntity("/sessions",
				new HttpEntity<>("{\"connectorId\":10}", headers), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("VALIDATION_ERROR");
		assertThat(response.getBody().message()).contains("userId");
		assertThat(sessionRepository.count()).isEqualTo(sessionsBefore);
		// tearDown's stationServer.verify() proves no station call was made
	}

	@Test
	void startSession_stationUnreachable_dependencyUnavailableAndNoSessionRow() {
		long sessionsBefore = sessionRepository.count();
		stationServer.expect(requestTo(CONNECTOR_10_URL)).andExpect(method(HttpMethod.GET))
				.andRespond(withException(new SocketTimeoutException("simulated read timeout")));

		ResponseEntity<ErrorResponse> response =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 10L), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("DEPENDENCY_UNAVAILABLE");
		assertThat(response.getBody().message()).isEqualTo("Station Service is unreachable");
		assertThat(sessionRepository.count()).isEqualTo(sessionsBefore);
	}
}
