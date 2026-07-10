package com.chargesquare.session.station;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;

/**
 * Copies the caller's Authorization header onto outgoing station-service
 * calls. The internal call executes on behalf of the authenticated admin, so
 * we forward their token. Trade-off: this breaks for internal actions outside
 * a request context (e.g. a future cleanup job), which would need a minted
 * service token — see SECURITY.md. Outside a request context it simply sends
 * no header rather than failing.
 */
@Component
public class BearerTokenForwardingInterceptor implements ClientHttpRequestInterceptor {

	@Override
	public ClientHttpResponse intercept(HttpRequest request, byte[] body,
			ClientHttpRequestExecution execution) throws IOException {
		if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
			String authorization = attributes.getRequest().getHeader(HttpHeaders.AUTHORIZATION);
			if (authorization != null) {
				request.getHeaders().set(HttpHeaders.AUTHORIZATION, authorization);
			}
		}
		return execution.execute(request, body);
	}
}
