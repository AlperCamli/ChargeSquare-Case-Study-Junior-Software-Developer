package com.chargesquare.session.wallet;

import java.math.BigDecimal;

public record TopUpResponse(Long userId, BigDecimal balance) {
}
