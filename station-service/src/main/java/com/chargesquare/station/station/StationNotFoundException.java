package com.chargesquare.station.station;

import com.chargesquare.station.common.ApiException;
import org.springframework.http.HttpStatus;

public class StationNotFoundException extends ApiException {

	public StationNotFoundException(long stationId) {
		super(HttpStatus.NOT_FOUND, "STATION_NOT_FOUND", "Station " + stationId + " not found");
	}
}
