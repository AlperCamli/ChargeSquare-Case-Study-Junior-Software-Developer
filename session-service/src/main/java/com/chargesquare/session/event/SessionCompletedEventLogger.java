package com.chargesquare.session.event;

import com.chargesquare.session.session.Session;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Logs the SessionCompleted domain event as one single-line JSON INFO line.
 * Log-only by design, no message broker (documented decision). The JSON is
 * hand-built: the shape is fixed and flat, a serializer would be ceremony.
 */
@Component
public class SessionCompletedEventLogger {

	private static final Logger log = LoggerFactory.getLogger(SessionCompletedEventLogger.class);

	public void logCompleted(Session session) {
		log.info("{\"event\":\"SessionCompleted\",\"sessionId\":%d,\"userId\":%d,\"connectorId\":%d,\"energyKwh\":%s,\"cost\":%s,\"occurredAt\":\"%s\"}"
				.formatted(session.getId(), session.getUserId(), session.getConnectorId(),
						session.getEnergyKwh().toPlainString(), session.getCost().toPlainString(),
						session.getEndedAt()));
	}
}
