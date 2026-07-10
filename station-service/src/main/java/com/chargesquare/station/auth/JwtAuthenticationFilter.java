package com.chargesquare.station.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Reads the Authorization: Bearer header, validates the token, and puts the
 * role claim into the security context. Expired or garbage tokens leave the
 * request unauthenticated — the entry point then answers 401, never a 500.
 */
@Component
public class JwtAuthenticationFilter extends OncePerRequestFilter {

	private static final String BEARER_PREFIX = "Bearer ";

	private final JwtVerifier jwtVerifier;

	public JwtAuthenticationFilter(JwtVerifier jwtVerifier) {
		this.jwtVerifier = jwtVerifier;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
			FilterChain filterChain) throws ServletException, IOException {
		String header = request.getHeader(HttpHeaders.AUTHORIZATION);
		if (header != null && header.startsWith(BEARER_PREFIX)) {
			try {
				Claims claims = jwtVerifier.parse(header.substring(BEARER_PREFIX.length()));
				String role = claims.get("role", String.class);
				SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(
						claims.getSubject(), null, List.of(new SimpleGrantedAuthority("ROLE_" + role))));
			} catch (JwtException | IllegalArgumentException ex) {
				SecurityContextHolder.clearContext();
			}
		}
		filterChain.doFilter(request, response);
	}
}
