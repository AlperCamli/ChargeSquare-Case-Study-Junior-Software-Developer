package com.chargesquare.session;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;

// auth is a JWT filter, not a UserDetailsService — stop Boot from generating a default user
@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class)
public class SessionServiceApplication {

	public static void main(String[] args) {
		SpringApplication.run(SessionServiceApplication.class, args);
	}

}
