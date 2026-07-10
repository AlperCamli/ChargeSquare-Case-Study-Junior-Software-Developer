package com.chargesquare.session.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

/**
 * Issues and validates HS256 JWTs with the secret shared by both services.
 * Startup fails fast on a missing/blank secret — a misconfigured deployment
 * must not run with an empty key (Keys.hmacShaKeyFor additionally rejects
 * keys shorter than 32 bytes).
 */
@Component
public class JwtService {

	private final SecretKey key;
	private final Duration expiry;

	public JwtService(@Value("${security.jwt.secret}") String secret,
			@Value("${security.jwt.expiry-minutes}") long expiryMinutes) {
		if (secret.isBlank()) {
			throw new IllegalStateException(
					"JWT_SECRET must be set: any long random string, at least 32 bytes for HS256");
		}
		this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
		this.expiry = Duration.ofMinutes(expiryMinutes);
	}

	public IssuedToken issue(String username, PanelRole role) {
		Instant expiresAt = Instant.now().plus(expiry);
		String token = Jwts.builder()
				.subject(username)
				.claim("role", role.name())
				.issuedAt(new Date())
				.expiration(Date.from(expiresAt))
				.signWith(key)
				.compact();
		return new IssuedToken(token, expiresAt);
	}

	/**
	 * @throws io.jsonwebtoken.JwtException on bad signature, expired token, or garbage input
	 */
	public Claims parse(String token) {
		return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
	}

	public record IssuedToken(String token, Instant expiresAt) {
	}
}
