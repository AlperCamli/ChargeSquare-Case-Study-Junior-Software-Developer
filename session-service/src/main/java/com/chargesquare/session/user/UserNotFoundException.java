package com.chargesquare.session.user;

import com.chargesquare.session.common.ApiException;
import org.springframework.http.HttpStatus;

public class UserNotFoundException extends ApiException {

	public UserNotFoundException(long userId) {
		super(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "User " + userId + " not found");
	}
}
