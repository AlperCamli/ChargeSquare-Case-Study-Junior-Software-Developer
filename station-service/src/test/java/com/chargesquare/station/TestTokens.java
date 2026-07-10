package com.chargesquare.station;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

/**
 * Mints JWTs directly with the test secret — faster than logging in per test
 * (and station-service has no login endpoint anyway). Tests register
 * {@link #SECRET} as security.jwt.secret so the service accepts these tokens.
 */
public final class TestTokens {

	public static final String SECRET = "test-only-secret-with-at-least-32-bytes!";

	private static final SecretKey KEY = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

	private TestTokens() {
	}

	public static String admin() {
		return token("admin", "ADMIN", Instant.now().plusSeconds(3600));
	}

	public static String viewer() {
		return token("viewer", "VIEWER", Instant.now().plusSeconds(3600));
	}

	public static String expiredAdmin() {
		return token("admin", "ADMIN", Instant.now().minusSeconds(60));
	}

	private static String token(String username, String role, Instant expiresAt) {
		return Jwts.builder()
				.subject(username)
				.claim("role", role)
				.issuedAt(Date.from(Instant.now().minusSeconds(120)))
				.expiration(Date.from(expiresAt))
				.signWith(KEY)
				.compact();
	}
}
