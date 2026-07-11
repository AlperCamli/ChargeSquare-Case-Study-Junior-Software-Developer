package com.chargesquare.session.user;

import java.math.BigDecimal;

public record UserResponse(Long userId, String name, BigDecimal balance, String currency) {
}
