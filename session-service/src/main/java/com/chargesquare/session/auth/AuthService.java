package com.chargesquare.session.auth;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	private final PanelUserRepository panelUserRepository;
	private final PasswordEncoder passwordEncoder;
	private final JwtService jwtService;

	public AuthService(PanelUserRepository panelUserRepository, PasswordEncoder passwordEncoder,
			JwtService jwtService) {
		this.panelUserRepository = panelUserRepository;
		this.passwordEncoder = passwordEncoder;
		this.jwtService = jwtService;
	}

	public LoginResponse login(LoginRequest request) {
		PanelUser user = panelUserRepository.findByUsername(request.username())
				.filter(found -> passwordEncoder.matches(request.password(), found.getPasswordHash()))
				.orElseThrow(() -> {
					log.warn("login failed: {}", request.username());
					return new InvalidCredentialsException();
				});
		JwtService.IssuedToken issued = jwtService.issue(user.getUsername(), user.getRole());
		log.info("login succeeded: {}", user.getUsername());
		return new LoginResponse(issued.token(), user.getRole(), issued.expiresAt());
	}
}
