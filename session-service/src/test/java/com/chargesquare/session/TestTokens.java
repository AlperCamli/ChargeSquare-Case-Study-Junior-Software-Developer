package com.chargesquare.session;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;

/**
 * Mints JWTs directly with the test secret — faster than logging in per test.
 * Tests register {@link #SECRET} as security.jwt.secret so the services
 * accept these tokens.
 */
public final class TestTokens {

	public static final String SECRET = "test-only-secret-with-at-least-32-bytes!";

	private static final SecretKey KEY = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));

	private TestTokens() {
	}

	public static String admin() {
		return token("admin", "ADMIN");
	}

	public static String viewer() {
		return token("viewer", "VIEWER");
	}

	private static String token(String username, String role) {
		return Jwts.builder()
				.subject(username)
				.claim("role", role)
				.issuedAt(new Date())
				.expiration(Date.from(Instant.now().plusSeconds(3600)))
				.signWith(KEY)
				.compact();
	}
}
