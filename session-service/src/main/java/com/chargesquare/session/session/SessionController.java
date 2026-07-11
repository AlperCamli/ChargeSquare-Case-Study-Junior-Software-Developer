package com.chargesquare.session.session;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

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

	@PostMapping("/sessions/{id}/stop")
	public SessionResponse stop(@PathVariable long id,
			@RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
			@Valid @RequestBody StopSessionRequest request) {
		return sessionService.stop(id, request, idempotencyKey);
	}

	@GetMapping("/sessions")
	public List<SessionResponse> getAllSessions() {
		return sessionService.getAllSessions();
	}

	@GetMapping("/sessions/{id}")
	public SessionResponse getSession(@PathVariable long id) {
		return sessionService.getSession(id);
	}

	@GetMapping("/users/{userId}/sessions")
	public List<SessionResponse> getUserSessions(@PathVariable long userId) {
		return sessionService.getUserSessions(userId);
	}
}
