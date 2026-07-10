package com.chargesquare.session.session;

import jakarta.validation.constraints.NotNull;

public record StartSessionRequest(
		@NotNull Long userId,
		@NotNull Long connectorId) {
}
