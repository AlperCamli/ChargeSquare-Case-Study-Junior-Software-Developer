package com.chargesquare.station.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;

/**
 * Validates HS256 JWTs issued by session-service with the shared secret —
 * this service never issues tokens. Startup fails fast on a missing/blank
 * secret (Keys.hmacShaKeyFor additionally rejects keys shorter than 32 bytes).
 */
@Component
public class JwtVerifier {

	private final SecretKey key;

	public JwtVerifier(@Value("${security.jwt.secret}") String secret) {
		if (secret.isBlank()) {
			throw new IllegalStateException(
					"JWT_SECRET must be set: any long random string, at least 32 bytes for HS256");
		}
		this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
	}

	/**
	 * @throws io.jsonwebtoken.JwtException on bad signature, expired token, or garbage input
	 */
	public Claims parse(String token) {
		return Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload();
	}
}
