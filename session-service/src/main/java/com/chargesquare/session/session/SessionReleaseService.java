package com.chargesquare.session.session;

import com.chargesquare.session.station.StationClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Serializes connector cleanup for concurrent stop/retry requests. */
@Service
public class SessionReleaseService {

	private final SessionRepository sessionRepository;
	private final StationClient stationClient;

	public SessionReleaseService(SessionRepository sessionRepository, StationClient stationClient) {
		this.sessionRepository = sessionRepository;
		this.stationClient = stationClient;
	}

	@Transactional
	public void releaseIfPending(long sessionId) {
		Session session = sessionRepository.findByIdForConnectorRelease(sessionId)
				.orElseThrow(() -> new SessionNotFoundException(sessionId));
		if (!session.isConnectorReleasePending()) {
			return;
		}

		// The row lock prevents concurrent stop/retry requests from issuing duplicate
		// release calls. A failure rolls this transaction back, preserving pending=true.
		stationClient.release(session.getConnectorId());
		session.markConnectorReleased();
	}
}
