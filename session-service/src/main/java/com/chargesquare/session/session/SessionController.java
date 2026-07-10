package com.chargesquare.session.session;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class SessionController {

	private final SessionService sessionService;

	public SessionController(SessionService sessionService) {
		this.sessionService = sessionService;
	}

	@PostMapping("/sessions")
	@ResponseStatus(HttpStatus.CREATED)
	public SessionResponse start(@Valid @RequestBody StartSessionRequest request) {
		return sessionService.start(request);
	}
}
