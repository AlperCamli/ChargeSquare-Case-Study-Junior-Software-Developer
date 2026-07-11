package com.chargesquare.station.connector;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ConnectorRepository extends JpaRepository<Connector, Long> {

	List<Connector> findByStationIdOrderById(Long stationId);

	long countByStationId(long stationId);

	// Conditional update makes occupy race-safe without pessimistic locking:
	// of two concurrent occupies, only one finds status AVAILABLE and updates.
	@Modifying
	@Query(value = "UPDATE station.connectors SET status = 'OCCUPIED' WHERE id = :id AND status = 'AVAILABLE'",
			nativeQuery = true)
	int occupyIfAvailable(@Param("id") long id);

	// Unconditional, so release is idempotent by construction.
	@Modifying
	@Query(value = "UPDATE station.connectors SET status = 'AVAILABLE' WHERE id = :id", nativeQuery = true)
	int release(@Param("id") long id);
}
