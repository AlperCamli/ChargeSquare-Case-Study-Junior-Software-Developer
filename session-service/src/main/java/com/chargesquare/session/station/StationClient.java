package com.chargesquare.session.station;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

/**
 * HTTP client for station-service. Translates station's responses into this
 * service's exceptions so the service layer never sees HTTP details.
 * Timeouts (2s connect/read via spring.http.client.*): fail fast — documented
 * decision, no retries.
 */
@Component
public class StationClient {

	private final RestClient restClient;

	public StationClient(RestClient.Builder builder, @Value("${station-service.url}") String baseUrl,
			BearerTokenForwardingInterceptor tokenForwarding) {
		this.restClient = builder.baseUrl(baseUrl).requestInterceptor(tokenForwarding).build();
	}

	public ConnectorSnapshot getConnector(long connectorId) {
		try {
			return restClient.get()
					.uri("/connectors/{id}", connectorId)
					.retrieve()
					.body(ConnectorSnapshot.class);
		} catch (HttpClientErrorException.NotFound ex) {
			throw new ConnectorNotFoundException(connectorId);
		} catch (ResourceAccessException ex) {
			throw new DependencyUnavailableException();
		}
	}

	public void occupy(long connectorId) {
		try {
			restClient.post()
					.uri("/connectors/{id}/occupy", connectorId)
					.retrieve()
					.toBodilessEntity();
		} catch (HttpClientErrorException.NotFound ex) {
			throw new ConnectorNotFoundException(connectorId);
		} catch (HttpClientErrorException.Conflict ex) {
			throw new ConnectorOccupiedException(connectorId);
		} catch (ResourceAccessException ex) {
			throw new DependencyUnavailableException();
		}
	}

	public void release(long connectorId) {
		try {
			restClient.post()
					.uri("/connectors/{id}/release", connectorId)
					.retrieve()
					.toBodilessEntity();
		} catch (HttpClientErrorException.NotFound ex) {
			throw new ConnectorNotFoundException(connectorId);
		} catch (ResourceAccessException ex) {
			throw new DependencyUnavailableException();
		}
	}
}
