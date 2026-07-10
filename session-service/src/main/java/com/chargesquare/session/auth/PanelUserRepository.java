package com.chargesquare.session.auth;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface PanelUserRepository extends JpaRepository<PanelUser, Long> {

	Optional<PanelUser> findByUsername(String username);
}
