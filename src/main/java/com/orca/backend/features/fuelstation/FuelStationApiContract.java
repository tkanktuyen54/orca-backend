package com.orca.backend.features.fuelstation;

public final class FuelStationApiContract {

	private static final String BASE = "/api/fuel-management/v1";

	public static final String STATIONS = BASE + "/internal-fuel-stations";
	public static final String REQUESTS = BASE + "/internal-fuel-station-requests";
	public static final String CREATION_REQUESTS = BASE + "/internal-fuel-station-creation-requests";
	public static final String ACTOR_HEADER = "X-Fuel-Actor";
	public static final String XLSX_CONTENT_TYPE = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

	private FuelStationApiContract() {
	}

	public static String documentUrl(Long id) {
		return id == null ? null : STATIONS + "/documents/" + id;
	}

	public static String requestDetailUrl(long id) {
		return REQUESTS + "/" + id;
	}
}
