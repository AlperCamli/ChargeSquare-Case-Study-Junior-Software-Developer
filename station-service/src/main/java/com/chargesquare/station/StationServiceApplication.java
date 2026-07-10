package com.chargesquare.station;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

// auth is a JWT filter, not a UserDetailsService — stop Boot from generating a default user
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class StationServiceApplication {

	public static void main(String[] args) {
		SpringApplication.run(StationServiceApplication.class, args);
	}

}
