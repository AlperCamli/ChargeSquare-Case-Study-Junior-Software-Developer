package com.chargesquare.session.auth;

import java.time.Instant;

public record LoginResponse(String token, PanelRole role, Instant expiresAt) {
}
