package com.chargesquare.session;

import com.chargesquare.session.auth.LoginRequest;
import com.chargesquare.session.auth.LoginResponse;
import com.chargesquare.session.auth.PanelRole;
import com.chargesquare.session.common.ErrorResponse;
import com.chargesquare.session.session.Session;
import com.chargesquare.session.session.SessionRepository;
import com.chargesquare.session.session.SessionResponse;
import com.chargesquare.session.session.StartSessionRequest;
import com.chargesquare.session.user.UserResponse;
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
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Auth matrix for session-service: login (which also proves the committed
 * BCrypt seed hashes work), 401 without/with a bad token, and role
 * enforcement. Domain behavior itself is covered by the lifecycle test.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Testcontainers
class SessionAuthIntegrationTest {

	@Container
	@ServiceConnection
	static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

	@DynamicPropertySource
	static void jwtSecret(DynamicPropertyRegistry registry) {
		registry.add("security.jwt.secret", () -> TestTokens.SECRET);
	}

	@Autowired
	private TestRestTemplate restTemplate;

	@Autowired
	private SessionRepository sessionRepository;

	@BeforeEach
	void stripDefaultAuth() {
		// guard against a context-cached TestRestTemplate carrying another class's admin interceptor
		restTemplate.getRestTemplate().setInterceptors(List.of());
	}

	@Test
	void login_adminCredentials_returnsTokenThatWorksOnProtectedGet() {
		ResponseEntity<LoginResponse> login = restTemplate.postForEntity(
				"/auth/login", new LoginRequest("admin", "admin123"), LoginResponse.class);

		assertThat(login.getStatusCode()).isEqualTo(HttpStatus.OK);
		LoginResponse body = login.getBody();
		assertThat(body).isNotNull();
		assertThat(body.role()).isEqualTo(PanelRole.ADMIN);
		assertThat(body.expiresAt()).isAfter(Instant.now());

		ResponseEntity<SessionResponse[]> sessions = restTemplate.exchange(
				"/users/7/sessions", HttpMethod.GET, withBearer(body.token()), SessionResponse[].class);
		assertThat(sessions.getStatusCode()).isEqualTo(HttpStatus.OK);
	}

	@Test
	void login_badPassword_invalidCredentials() {
		ResponseEntity<ErrorResponse> response = restTemplate.postForEntity(
				"/auth/login", new LoginRequest("admin", "wrong-password"), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("INVALID_CREDENTIALS");
	}

	@Test
	void login_missingPassword_validationError() {
		ResponseEntity<ErrorResponse> response = restTemplate.postForEntity(
				"/auth/login", new LoginRequest("admin", null), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("VALIDATION_ERROR");
	}

	@Test
	void getSession_noToken_unauthorized() {
		ResponseEntity<ErrorResponse> response =
				restTemplate.getForEntity("/sessions/1", ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("UNAUTHORIZED");
	}

	@Test
	void getSession_garbageToken_unauthorized() {
		ResponseEntity<ErrorResponse> response = restTemplate.exchange(
				"/sessions/1", HttpMethod.GET, withBearer("not-a-jwt"), ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("UNAUTHORIZED");
	}

	@Test
	void walletTopUp_viewerToken_forbidden() {
		ResponseEntity<ErrorResponse> response = restTemplate.exchange(
				"/users/7/wallet/topup", HttpMethod.POST,
				new HttpEntity<>("{\"amount\":100.00}", jsonBearerHeaders(TestTokens.viewer())),
				ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("FORBIDDEN");
	}

	@Test
	void startSession_viewerToken_forbidden() {
		ResponseEntity<ErrorResponse> response = restTemplate.exchange(
				"/sessions", HttpMethod.POST,
				new HttpEntity<>(new StartSessionRequest(7L, 10L), bearerHeaders(TestTokens.viewer())),
				ErrorResponse.class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
		assertThat(response.getBody()).isNotNull();
		assertThat(response.getBody().error()).isEqualTo("FORBIDDEN");
	}

	// GET /sessions backs the Stage 2 ops panel: read for any authenticated role,
	// 401 without a token, newest session first.
	@Test
	void listAllSessions_viewerTokenOkNewestFirst_noTokenUnauthorized() {
		long olderId = sessionRepository.save(newActiveSession()).getId();
		long newerId = sessionRepository.save(newActiveSession()).getId();

		ResponseEntity<SessionResponse[]> list = restTemplate.exchange(
				"/sessions", HttpMethod.GET, withBearer(TestTokens.viewer()), SessionResponse[].class);

		assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
		assertThat(list.getBody()).isNotNull();
		List<Long> ids = Arrays.stream(list.getBody()).map(SessionResponse::sessionId).toList();
		assertThat(ids).containsSubsequence(newerId, olderId);

		ResponseEntity<ErrorResponse> noToken = restTemplate.getForEntity("/sessions", ErrorResponse.class);
		assertThat(noToken.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(noToken.getBody()).isNotNull();
		assertThat(noToken.getBody().error()).isEqualTo("UNAUTHORIZED");
	}

	// GET /users backs the panel's Users tab: read for any authenticated role,
	// 401 without a token. Exact balances are stable because this class never
	// mutates wallets (unlike the lifecycle test).
	@Test
	void listUsers_viewerTokenOk_returnsSeededUsersWithBalances_noTokenUnauthorized() {
		ResponseEntity<UserResponse[]> list = restTemplate.exchange(
				"/users", HttpMethod.GET, withBearer(TestTokens.viewer()), UserResponse[].class);

		assertThat(list.getStatusCode()).isEqualTo(HttpStatus.OK);
		UserResponse[] users = list.getBody();
		assertThat(users).hasSize(3);
		assertThat(users[0].userId()).isEqualTo(7L);
		assertThat(users[0].name()).isEqualTo("Demo Driver");
		assertThat(users[0].balance()).isEqualByComparingTo("500.00");
		assertThat(users[1].userId()).isEqualTo(8L);
		assertThat(users[1].name()).isEqualTo("Ayşe Yılmaz");
		assertThat(users[1].balance()).isEqualByComparingTo("250.00");
		assertThat(users[2].userId()).isEqualTo(9L);
		assertThat(users[2].name()).isEqualTo("Mehmet Kaya");
		assertThat(users[2].balance()).isEqualByComparingTo("-75.50");
		assertThat(users[2].currency()).isEqualTo("TRY");

		ResponseEntity<ErrorResponse> noToken = restTemplate.getForEntity("/users", ErrorResponse.class);
		assertThat(noToken.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
		assertThat(noToken.getBody()).isNotNull();
		assertThat(noToken.getBody().error()).isEqualTo("UNAUTHORIZED");
	}

	@Test
	void getUserSessions_viewerToken_ok() {
		ResponseEntity<SessionResponse[]> response = restTemplate.exchange(
				"/users/7/sessions", HttpMethod.GET, withBearer(TestTokens.viewer()), SessionResponse[].class);

		assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
	}

	private Session newActiveSession() {
		return new Session(7L, 10L, Instant.now(), new BigDecimal("8.50"), new BigDecimal("2.00"), "TRY");
	}

	private HttpEntity<Void> withBearer(String token) {
		return new HttpEntity<>(bearerHeaders(token));
	}

	private HttpHeaders bearerHeaders(String token) {
		HttpHeaders headers = new HttpHeaders();
		headers.setBearerAuth(token);
		return headers;
	}

	private HttpHeaders jsonBearerHeaders(String token) {
		HttpHeaders headers = bearerHeaders(token);
		headers.setContentType(MediaType.APPLICATION_JSON);
		return headers;
	}
}
