package com.planner.domain;

/** 장소. 좌표를 모르면 lat/lng는 null. */
public record Place(String name, String link, String address, Double lat, Double lng) {

	public boolean hasLocation() {
		return lat != null && lng != null;
	}

}
