package com.chargesquare.session;

import com.chargesquare.session.common.ErrorResponse;
import com.chargesquare.session.session.Session;
import com.chargesquare.session.session.SessionRepository;
import com.chargesquare.session.session.SessionResponse;
import com.chargesquare.session.session.SessionStatus;
import com.chargesquare.session.session.StartSessionRequest;
import com.chargesquare.session.session.StopSessionRequest;
import com.chargesquare.session.wallet.TopUpResponse;
import com.chargesquare.session.wallet.WalletRepository;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.client.MockRestServiceServer;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withException;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Drives the session lifecycle (start and stop) against real Postgres
 * (Testcontainers). Station-service HTTP calls go through the real RestClient
 * but are answered by a MockRestServiceServer bound to the client's builder,
 * so error translation (404/409/transport failure) is exercised for real.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class SessionLifecycleIntegrationTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@DynamicPropertySource
	static void jwtSecret(DynamicPropertyRegistry registry) {
		registry.add("security.jwt.secret", () -> TestTokens.SECRET);
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class StationStubConfig {

		@Bean
		MockServerRestClientCustomizer mockServerRestClientCustomizer() {
			return new MockServerRestClientCustomizer();
		}
	}

	private static final String CONNECTOR_10_URL = "http://localhost:8081/connectors/10";
	private static final String OCCUPY_10_URL = "http://localhost:8081/connectors/10/occupy";
	private static final String RELEASE_10_URL = "http://localhost:8081/connectors/10/release";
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
	private WalletRepository walletRepository;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@Autowired
	private MockServerRestClientCustomizer stationCustomizer;

	private MockRestServiceServer stationServer;

	@BeforeEach
	void setUp() {
		stationServer = stationCustomizer.getServer();
		// These tests cover domain logic, not auth, so every request runs as ADMIN.
		restTemplate.getRestTemplate().setInterceptors(List.of((request, body, execution) -> {
			request.getHeaders().setBearerAuth(TestTokens.admin());
			return execution.execute(request, body);
		}));
		// Make each test independent of execution order: wipe sessions and restore
		// the seeded wallet balance. The identity sequence keeps advancing, so
		// tests use the returned session id instead of assuming the canonical 100.
		jdbcTemplate.update("DELETE FROM session.sessions");
		jdbcTemplate.update("UPDATE session.wallets SET balance = 500.00 WHERE user_id = 7");
	}

	@AfterEach
	void tearDown() {
		stationServer.verify();
		stationServer.reset();
	}

	// --- start flow ---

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
		assertThat(body.sessionId()).isNotNull();
		assertThat(body.userId()).isEqualTo(7L);
		assertThat(body.connectorId()).isEqualTo(10L);
		assertThat(body.status()).isEqualTo(SessionStatus.ACTIVE);
		assertThat(body.startedAt()).isNotNull();
		assertThat(body.tariffSnapshot().pricePerKwh()).isEqualByComparingTo("8.50");
		assertThat(body.tariffSnapshot().startFee()).isEqualByComparingTo("2.00");
		assertThat(body.tariffSnapshot().currency()).isEqualTo("TRY");

		Session saved = sessionRepository.findById(body.sessionId()).orElseThrow();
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

	// One active session per user: while a session is ACTIVE, a second start for
	// the same user is rejected — even on a different connector — before any
	// station call, so no connector is touched and no session row is created.
	@Test
	void startSession_userAlreadyHasActiveSession_conflictNoStationCallNoSessionRow() {
		expectStartCallsOnConnector10();
		postStartSession();
		long sessionsBefore = sessionRepository.count();

		ResponseEntity<ErrorResponse> response =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 11L), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("SESSION_ALREADY_ACTIVE");
		assertThat(sessionRepository.count()).isEqualTo(sessionsBefore);
		// tearDown's stationServer.verify() proves the second start made no station call
	}

	@Test
	void startSession_missingUserId_validationErrorAndNoStationCall() {
		long sessionsBefore = sessionRepository.count();

		ResponseEntity<ErrorResponse> response =
				restTemplate.postForEntity("/sessions", jsonEntity("{\"connectorId\":10}"), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("VALIDATION_ERROR");
		assertThat(response.getBody().message()).contains("userId");
		assertThat(sessionRepository.count()).isEqualTo(sessionsBefore);
		// tearDown's stationServer.verify() proves no station call was made
	}

	@Test
	void startSession_unknownUser_notFoundNoStationCallNoSessionRow() {
		long sessionsBefore = sessionRepository.count();

		ResponseEntity<ErrorResponse> response =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(999L, 10L), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("USER_NOT_FOUND");
		assertThat(sessionRepository.count()).isEqualTo(sessionsBefore);
		// tearDown's stationServer.verify() proves no station call was made
	}

	// Debt gate: a strictly negative balance blocks new starts until the wallet
	// is topped up. The guard runs before any station call, so a rejected start
	// never touches the connector.
	@Test
	void startSession_negativeBalance_insufficientBalanceNoStationCallNoSessionRow() {
		jdbcTemplate.update("UPDATE session.wallets SET balance = -58.25 WHERE user_id = 7");
		long sessionsBefore = sessionRepository.count();

		ResponseEntity<ErrorResponse> response =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 10L), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("INSUFFICIENT_BALANCE");
		assertThat(response.getBody().message()).contains("pay your debt");
		assertThat(sessionRepository.count()).isEqualTo(sessionsBefore);
		// tearDown's stationServer.verify() proves the connector was never touched
	}

	// Zero is not negative: a fully drained wallet may still start.
	@Test
	void startSession_zeroBalance_starts() {
		jdbcTemplate.update("UPDATE session.wallets SET balance = 0.00 WHERE user_id = 7");
		expectStartCallsOnConnector10();

		ResponseEntity<SessionResponse> response =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 10L), SessionResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
	}

	// Recovery path: blocked start → top-up clears the debt → the retry succeeds.
	@Test
	void startSession_afterTopUpClearsDebt_succeeds() {
		jdbcTemplate.update("UPDATE session.wallets SET balance = -58.25 WHERE user_id = 7");

		ResponseEntity<ErrorResponse> blocked =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 10L), ErrorResponse.class);
		assertThat(blocked.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(blocked.getBody()).isNotNull();
		assertThat(blocked.getBody().error()).isEqualTo("INSUFFICIENT_BALANCE");

		ResponseEntity<TopUpResponse> topUp = restTemplate.postForEntity(
				"/users/7/wallet/topup", jsonEntity("{\"amount\":100.00}"), TopUpResponse.class);
		assertThat(topUp.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(topUp.getBody()).isNotNull();
		assertThat(topUp.getBody().balance()).isEqualByComparingTo("41.75");

		expectStartCallsOnConnector10();
		ResponseEntity<SessionResponse> retried =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 10L), SessionResponse.class);
		assertThat(retried.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		assertThat(retried.getBody()).isNotNull();
		assertThat(retried.getBody().status()).isEqualTo(SessionStatus.ACTIVE);
	}

	@Test
	void startSession_malformedJsonBody_validationError() {
		ResponseEntity<ErrorResponse> response =
				restTemplate.postForEntity("/sessions", jsonEntity("{\"userId\":"), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("VALIDATION_ERROR");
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
		assertThat(response.getBody().message()).isEqualTo("Station Service is unavailable");
		assertThat(sessionRepository.count()).isEqualTo(sessionsBefore);
	}

	@Test
	void startSession_stationServerError_dependencyUnavailableAndNoSessionRow() {
		long sessionsBefore = sessionRepository.count();
		stationServer.expect(requestTo(CONNECTOR_10_URL)).andExpect(method(HttpMethod.GET))
				.andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR));

		ResponseEntity<ErrorResponse> response =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 10L), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("DEPENDENCY_UNAVAILABLE");
		assertThat(sessionRepository.count()).isEqualTo(sessionsBefore);
	}

	// --- stop flow ---

	@Test
	void stopSession_fullLifecycle_chargesWalletReleasesConnector_secondStopConflicts() {
		expectStartCallsOnConnector10();
		stationServer.expect(requestTo(RELEASE_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"AVAILABLE\"}", MediaType.APPLICATION_JSON));
		long sessionId = postStartSession();

		ResponseEntity<SessionResponse> response = restTemplate.postForEntity(
				"/sessions/" + sessionId + "/stop", new StopSessionRequest(new BigDecimal("12.5")),
				SessionResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		SessionResponse body = response.getBody();
		assertThat(body).isNotNull();
		assertThat(body.sessionId()).isEqualTo(sessionId);
		assertThat(body.status()).isEqualTo(SessionStatus.COMPLETED);
		assertThat(body.startedAt()).isNotNull();
		assertThat(body.endedAt()).isNotNull();
		assertThat(body.energyKwh()).isEqualByComparingTo("12.5");
		assertThat(body.cost()).isEqualByComparingTo("108.25");
		assertThat(body.currency()).isEqualTo("TRY");
		assertThat(body.walletBalanceAfter()).isEqualByComparingTo("391.75");

		Session completed = sessionRepository.findById(sessionId).orElseThrow();
		assertThat(completed.getStatus()).isEqualTo(SessionStatus.COMPLETED);
		assertThat(completed.getEndedAt()).isNotNull();
		assertThat(completed.getEnergyKwh()).isEqualByComparingTo("12.5");
		assertThat(completed.getCost()).isEqualByComparingTo("108.25");
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("391.75");
		// tearDown's stationServer.verify() proves release WAS called exactly once

		// stop the same session again: 409 and no double charge
		ResponseEntity<ErrorResponse> secondStop = restTemplate.postForEntity(
				"/sessions/" + sessionId + "/stop", new StopSessionRequest(new BigDecimal("12.5")),
				ErrorResponse.class);

		assertThat(secondStop.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(secondStop.getBody()).isNotNull();
		assertThat(secondStop.getBody().error()).isEqualTo("SESSION_NOT_ACTIVE");
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("391.75");
	}

	@Test
	void stopSession_unknownSession_notFound() {
		ResponseEntity<ErrorResponse> response = restTemplate.postForEntity(
				"/sessions/999/stop", new StopSessionRequest(new BigDecimal("12.5")), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("SESSION_NOT_FOUND");
	}

	@Test
	void stopSession_invalidEnergy_validationErrorAndNoStateChange() {
		expectStartCallsOnConnector10();
		long sessionId = postStartSession();

		ResponseEntity<ErrorResponse> negative = restTemplate.postForEntity(
				"/sessions/" + sessionId + "/stop", jsonEntity("{\"energyKwh\":-1}"), ErrorResponse.class);
		ResponseEntity<ErrorResponse> missing = restTemplate.postForEntity(
				"/sessions/" + sessionId + "/stop", jsonEntity("{}"), ErrorResponse.class);

		assertThat(negative.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(negative.getBody()).isNotNull();
		assertThat(negative.getBody().error()).isEqualTo("VALIDATION_ERROR");
		assertThat(missing.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(missing.getBody()).isNotNull();
		assertThat(missing.getBody().error()).isEqualTo("VALIDATION_ERROR");

		Session session = sessionRepository.findById(sessionId).orElseThrow();
		assertThat(session.getStatus()).isEqualTo(SessionStatus.ACTIVE);
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("500.00");
	}

	// Documented policy: energy is already delivered, so the balance may go negative.
	@Test
	void stopSession_costExceedsBalance_balanceGoesNegative() {
		expectStartCallsOnConnector10();
		stationServer.expect(requestTo(RELEASE_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"AVAILABLE\"}", MediaType.APPLICATION_JSON));
		long sessionId = postStartSession();

		// 100 × 8.50 + 2.00 = 852.00 > seeded 500.00
		ResponseEntity<SessionResponse> response = restTemplate.postForEntity(
				"/sessions/" + sessionId + "/stop", new StopSessionRequest(new BigDecimal("100")),
				SessionResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().cost()).isEqualByComparingTo("852.00");
		assertThat(response.getBody().walletBalanceAfter()).isEqualByComparingTo("-352.00");
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("-352.00");
	}

	// A release failure is visible as 503 and remains durably pending. Retrying the
	// same idempotent stop repairs the connector without a second wallet debit.
	@Test
	void stopSession_releaseFailure_returns503AndSameKeyRetryRepairsWithoutSecondDebit() {
		expectStartCallsOnConnector10();
		stationServer.expect(requestTo(RELEASE_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withException(new SocketTimeoutException("simulated release failure")));
		stationServer.expect(requestTo(RELEASE_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"AVAILABLE\"}", MediaType.APPLICATION_JSON));
		long sessionId = postStartSession();
		String key = "release-retry-" + sessionId;

		ResponseEntity<ErrorResponse> failed = restTemplate.postForEntity(
				"/sessions/" + sessionId + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", key), ErrorResponse.class);

		assertThat(failed.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
		assertThat(failed.getBody()).isNotNull();
		assertThat(failed.getBody().error()).isEqualTo("DEPENDENCY_UNAVAILABLE");
		Session pending = sessionRepository.findById(sessionId).orElseThrow();
		assertThat(pending.getStatus()).isEqualTo(SessionStatus.COMPLETED);
		assertThat(pending.isConnectorReleasePending()).isTrue();
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("391.75");

		ResponseEntity<SessionResponse> retried = restTemplate.postForEntity(
				"/sessions/" + sessionId + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", key), SessionResponse.class);

		assertThat(retried.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(retried.getBody()).isNotNull();
		assertThat(retried.getBody().walletBalanceAfter()).isEqualByComparingTo("391.75");
		assertThat(sessionRepository.findById(sessionId).orElseThrow().isConnectorReleasePending()).isFalse();
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("391.75");
	}

	// Proves the stop-twice guard under CONCURRENCY, not just sequentially: two stop
	// requests race over real HTTP across separate DB transactions, and the conditional
	// UPDATE (completeIfActive) guarantees exactly one winner — deterministic, not flaky.
	@Test
	void stopSession_concurrentDoubleStop_exactlyOneWinnerOneChargeOneRelease() throws Exception {
		expectStartCallsOnConnector10();
		stationServer.expect(requestTo(RELEASE_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"AVAILABLE\"}", MediaType.APPLICATION_JSON));
		long sessionId = postStartSession();

		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch startGate = new CountDownLatch(1);
		Callable<ResponseEntity<String>> stopCall = () -> {
			startGate.await();
			return restTemplate.postForEntity("/sessions/" + sessionId + "/stop",
					jsonEntity("{\"energyKwh\":12.5}"), String.class);
		};
		List<ResponseEntity<String>> responses;
		try {
			Future<ResponseEntity<String>> first = executor.submit(stopCall);
			Future<ResponseEntity<String>> second = executor.submit(stopCall);
			startGate.countDown();
			responses = List.of(first.get(), second.get());
		} finally {
			executor.shutdown();
		}

		assertThat(responses).extracting(ResponseEntity::getStatusCode)
				.containsExactlyInAnyOrder(HttpStatus.OK, HttpStatus.CONFLICT);
		String loserBody = responses.stream()
				.filter(r -> r.getStatusCode() == HttpStatus.CONFLICT)
				.findFirst().orElseThrow().getBody();
		assertThat(loserBody).contains("SESSION_NOT_ACTIVE");

		// wallet debited exactly once
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("391.75");
		// exactly one release call: the single expectation above must be satisfied by now
		stationServer.verify();
	}

	// --- idempotent stop (stretch): Idempotency-Key header ---

	@Test
	void stopSession_sameIdempotencyKeyRetry_replaysOriginalReceiptWithoutSecondDebit() {
		expectStartCallsOnConnector10();
		// exactly ONE release expectation: the replay must not touch the station
		stationServer.expect(requestTo(RELEASE_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"AVAILABLE\"}", MediaType.APPLICATION_JSON));
		long sessionId = postStartSession();

		ResponseEntity<SessionResponse> first = restTemplate.postForEntity("/sessions/" + sessionId + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", "retry-key-1"), SessionResponse.class);
		ResponseEntity<SessionResponse> replay = restTemplate.postForEntity("/sessions/" + sessionId + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", "retry-key-1"), SessionResponse.class);

		assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(replay.getStatusCode()).isEqualTo(HttpStatus.OK);
		SessionResponse original = first.getBody();
		SessionResponse replayed = replay.getBody();
		assertThat(original).isNotNull();
		assertThat(replayed).isNotNull();
		assertThat(replayed.sessionId()).isEqualTo(original.sessionId());
		assertThat(replayed.status()).isEqualTo(SessionStatus.COMPLETED);
		assertThat(replayed.startedAt()).isEqualTo(original.startedAt());
		assertThat(replayed.endedAt()).isEqualTo(original.endedAt());
		assertThat(replayed.energyKwh()).isEqualByComparingTo(original.energyKwh());
		assertThat(replayed.cost()).isEqualByComparingTo("108.25");
		assertThat(replayed.currency()).isEqualTo("TRY");
		assertThat(replayed.walletBalanceAfter()).isEqualByComparingTo("391.75");
		// the replay did not debit again
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("391.75");
	}

	@Test
	void stopSession_differentIdempotencyKeyOnCompletedSession_conflict() {
		expectStartCallsOnConnector10();
		stationServer.expect(requestTo(RELEASE_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"AVAILABLE\"}", MediaType.APPLICATION_JSON));
		long sessionId = postStartSession();

		ResponseEntity<SessionResponse> first = restTemplate.postForEntity("/sessions/" + sessionId + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", "actor-a-key"), SessionResponse.class);
		assertThat(first.getStatusCode()).isEqualTo(HttpStatus.OK);

		// a different actor's retry must not receive someone else's receipt
		ResponseEntity<ErrorResponse> other = restTemplate.postForEntity("/sessions/" + sessionId + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", "actor-b-key"), ErrorResponse.class);

		assertThat(other.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(other.getBody()).isNotNull();
		assertThat(other.getBody().error()).isEqualTo("SESSION_NOT_ACTIVE");
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("391.75");
	}

	// regression pin for the pre-key behavior: a session completed WITHOUT a key
	// never replays, even when the retry carries one
	@Test
	void stopSession_keyedRetryAfterKeylessStop_conflict() {
		expectStartCallsOnConnector10();
		stationServer.expect(requestTo(RELEASE_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"AVAILABLE\"}", MediaType.APPLICATION_JSON));
		long sessionId = postStartSession();

		ResponseEntity<SessionResponse> keyless = restTemplate.postForEntity("/sessions/" + sessionId + "/stop",
				new StopSessionRequest(new BigDecimal("12.5")), SessionResponse.class);
		assertThat(keyless.getStatusCode()).isEqualTo(HttpStatus.OK);

		ResponseEntity<ErrorResponse> keyedRetry = restTemplate.postForEntity("/sessions/" + sessionId + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", "late-key"), ErrorResponse.class);

		assertThat(keyedRetry.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
		assertThat(keyedRetry.getBody()).isNotNull();
		assertThat(keyedRetry.getBody().error()).isEqualTo("SESSION_NOT_ACTIVE");
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("391.75");
	}

	@Test
	void stopSession_blankOrOverlongIdempotencyKey_validationErrorNoStateChange() {
		expectStartCallsOnConnector10();
		long sessionId = postStartSession();

		ResponseEntity<ErrorResponse> blank = restTemplate.postForEntity("/sessions/" + sessionId + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", "   "), ErrorResponse.class);
		ResponseEntity<ErrorResponse> overlong = restTemplate.postForEntity("/sessions/" + sessionId + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", "k".repeat(101)), ErrorResponse.class);

		assertThat(blank.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(blank.getBody()).isNotNull();
		assertThat(blank.getBody().error()).isEqualTo("VALIDATION_ERROR");
		assertThat(overlong.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(overlong.getBody()).isNotNull();
		assertThat(overlong.getBody().error()).isEqualTo("VALIDATION_ERROR");

		assertThat(sessionRepository.findById(sessionId).orElseThrow().getStatus())
				.isEqualTo(SessionStatus.ACTIVE);
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("500.00");
	}

	// the unique index catches a key REUSED for a different session — 400, and the
	// second session's stop rolls back cleanly instead of surfacing a raw 500
	@Test
	void stopSession_keyReusedAcrossSessions_validationErrorNoStateChange() {
		expectStartCallsOnConnector10();
		stationServer.expect(requestTo(RELEASE_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"AVAILABLE\"}", MediaType.APPLICATION_JSON));
		expectStartCallsOnConnector10();

		long firstSession = postStartSession();
		ResponseEntity<SessionResponse> firstStop = restTemplate.postForEntity("/sessions/" + firstSession + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", "shared-key"), SessionResponse.class);
		assertThat(firstStop.getStatusCode()).isEqualTo(HttpStatus.OK);

		long secondSession = postStartSession();
		ResponseEntity<ErrorResponse> reused = restTemplate.postForEntity("/sessions/" + secondSession + "/stop",
				jsonEntityWithKey("{\"energyKwh\":12.5}", "shared-key"), ErrorResponse.class);

		assertThat(reused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(reused.getBody()).isNotNull();
		assertThat(reused.getBody().error()).isEqualTo("VALIDATION_ERROR");
		assertThat(sessionRepository.findById(secondSession).orElseThrow().getStatus())
				.isEqualTo(SessionStatus.ACTIVE);
		// only the first session was charged
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("391.75");
	}

	// Same-key concurrency: of two racing stops one settles and one replays — the
	// client gets two identical 200s and the wallet is debited exactly once.
	@Test
	void stopSession_concurrentSameKeyStops_twoReceiptsOneDebitOneRelease() throws Exception {
		expectStartCallsOnConnector10();
		stationServer.expect(requestTo(RELEASE_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"AVAILABLE\"}", MediaType.APPLICATION_JSON));
		long sessionId = postStartSession();

		ExecutorService executor = Executors.newFixedThreadPool(2);
		CountDownLatch startGate = new CountDownLatch(1);
		Callable<ResponseEntity<SessionResponse>> stopCall = () -> {
			startGate.await();
			return restTemplate.postForEntity("/sessions/" + sessionId + "/stop",
					jsonEntityWithKey("{\"energyKwh\":12.5}", "race-key"), SessionResponse.class);
		};
		List<ResponseEntity<SessionResponse>> responses;
		try {
			Future<ResponseEntity<SessionResponse>> first = executor.submit(stopCall);
			Future<ResponseEntity<SessionResponse>> second = executor.submit(stopCall);
			startGate.countDown();
			responses = List.of(first.get(), second.get());
		} finally {
			executor.shutdown();
		}

		assertThat(responses).allSatisfy(response -> {
			assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
			SessionResponse body = response.getBody();
			assertThat(body).isNotNull();
			assertThat(body.status()).isEqualTo(SessionStatus.COMPLETED);
			assertThat(body.cost()).isEqualByComparingTo("108.25");
			assertThat(body.walletBalanceAfter()).isEqualByComparingTo("391.75");
		});

		// wallet debited exactly once
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("391.75");
		// exactly one release call: the single expectation above must be satisfied by now
		stationServer.verify();
	}

	// --- wallet top-up (stretch) ---

	@Test
	void walletTopUp_increasesBalanceByExactlyAmount() {
		ResponseEntity<TopUpResponse> response = restTemplate.postForEntity(
				"/users/7/wallet/topup", jsonEntity("{\"amount\":100.00}"), TopUpResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().userId()).isEqualTo(7L);
		assertThat(response.getBody().balance()).isEqualByComparingTo("600.00");
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("600.00");
	}

	@Test
	void walletTopUp_zeroNegativeOrTooManyDecimals_validationErrorBalanceUnchanged() {
		ResponseEntity<ErrorResponse> zero = restTemplate.postForEntity(
				"/users/7/wallet/topup", jsonEntity("{\"amount\":0}"), ErrorResponse.class);
		ResponseEntity<ErrorResponse> negative = restTemplate.postForEntity(
				"/users/7/wallet/topup", jsonEntity("{\"amount\":-50}"), ErrorResponse.class);
		ResponseEntity<ErrorResponse> threeDecimals = restTemplate.postForEntity(
				"/users/7/wallet/topup", jsonEntity("{\"amount\":10.001}"), ErrorResponse.class);

		for (ResponseEntity<ErrorResponse> response : List.of(zero, negative, threeDecimals)) {
			assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
			assertThat(response.getBody()).isNotNull();
			assertThat(response.getBody().error()).isEqualTo("VALIDATION_ERROR");
		}
		assertThat(walletRepository.findById(7L).orElseThrow().getBalance()).isEqualByComparingTo("500.00");
	}

	@Test
	void walletTopUp_unknownUser_notFound() {
		ResponseEntity<ErrorResponse> response = restTemplate.postForEntity(
				"/users/999/wallet/topup", jsonEntity("{\"amount\":100.00}"), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("USER_NOT_FOUND");
	}

	// --- reads ---

	@Test
	void getUserSessions_unknownUserNotFound_knownUserWithNoSessionsEmptyList() {
		ResponseEntity<ErrorResponse> unknown =
				restTemplate.getForEntity("/users/999/sessions", ErrorResponse.class);
		assertThat(unknown.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
		assertThat(unknown.getBody()).isNotNull();
		assertThat(unknown.getBody().error()).isEqualTo("USER_NOT_FOUND");

		// setUp wiped all sessions, so seeded user 7 exists but has none
		ResponseEntity<SessionResponse[]> empty =
				restTemplate.getForEntity("/users/7/sessions", SessionResponse[].class);
		assertThat(empty.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(empty.getBody()).isEmpty();
	}

	// wrong HTTP method on an existing path is 405 with the standard body, not a raw 500
	@Test
	void deleteSession_methodNotAllowed() {
		ResponseEntity<ErrorResponse> response =
				restTemplate.exchange("/sessions/1", HttpMethod.DELETE, null, ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("METHOD_NOT_ALLOWED");
	}

	// MockRestServiceServer forbids adding expectations once a request was made,
	// so stubbing (expectStart…) and the actual start call are separate steps:
	// tests declare ALL station expectations first, then fire requests.
	private void expectStartCallsOnConnector10() {
		stationServer.expect(requestTo(CONNECTOR_10_URL)).andExpect(method(HttpMethod.GET))
				.andRespond(withSuccess(CONNECTOR_10_AVAILABLE_JSON, MediaType.APPLICATION_JSON));
		stationServer.expect(requestTo(OCCUPY_10_URL)).andExpect(method(HttpMethod.POST))
				.andRespond(withSuccess("{\"connectorId\":10,\"status\":\"OCCUPIED\"}", MediaType.APPLICATION_JSON));
	}

	private long postStartSession() {
		ResponseEntity<SessionResponse> response =
				restTemplate.postForEntity("/sessions", new StartSessionRequest(7L, 10L), SessionResponse.class);
		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CREATED);
		return response.getBody().sessionId();
	}

	private HttpEntity<String> jsonEntity(String body) {
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);
		return new HttpEntity<>(body, headers);
	}

	private HttpEntity<String> jsonEntityWithKey(String body, String idempotencyKey) {
		HttpHeaders headers = new HttpHeaders();
		headers.setContentType(MediaType.APPLICATION_JSON);
		headers.set("Idempotency-Key", idempotencyKey);
		return new HttpEntity<>(body, headers);
	}
}
