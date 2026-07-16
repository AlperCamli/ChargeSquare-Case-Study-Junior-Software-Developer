package com.chargesquare.session.session;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface SessionRepository extends JpaRepository<Session, Long> {

	List<Session> findByUserIdOrderById(Long userId);

	boolean existsByUserIdAndStatus(Long userId, SessionStatus status);

	List<Session> findAllByOrderByIdDesc();

	// Conditional update, same pattern as station's occupy: of two concurrent
	// stops only one finds status ACTIVE and updates, so the stop-twice guard
	// holds under concurrent requests, not just sequential ones.
	@Modifying
	@Query(value = "UPDATE session.sessions SET status = 'COMPLETED' WHERE id = :id AND status = 'ACTIVE'",
			nativeQuery = true)
	int completeIfActive(@Param("id") long id);


	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select session from Session session where session.id = :id")
	Optional<Session> findByIdForConnectorRelease(@Param("id") long id);
}
