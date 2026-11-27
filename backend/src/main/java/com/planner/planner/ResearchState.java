package com.planner.planner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.planner.domain.Enums.Category;
import com.planner.domain.Reason;
import com.planner.service.external.naver.PlaceObservation;

/**
 * 카테고리 조사 1건의 상태. 여러 Tool이 같은 상태를 공유한다 (findPlaces 결과를 다음 Tool 입력으로, F1204).
 */
public class ResearchState {

	/** @param fit 취향 일치 단계 (취향이 없으면 null) */
	public record Accepted(PlaceObservation place, List<Reason> reasons, List<String> notes,
			com.planner.domain.Enums.PreferenceFit fit) {
	}

	private final Category category;

	private final Set<String> excludedNames;

	private final Map<String, PlaceObservation> places = new LinkedHashMap<>();

	private final List<Accepted> accepted = new ArrayList<>();

	private final List<String> queries = new ArrayList<>();

	private boolean submitted;

	private int photoChecks;

	public ResearchState(Category category, Set<String> excludedNames) {
		this.category = category;
		this.excludedNames = Set.copyOf(excludedNames);
	}

	public Category category() {
		return category;
	}

	public boolean excluded(String name) {
		String n = normalize(name);
		return excludedNames.stream().anyMatch(e -> normalize(e).equals(n));
	}

	public void addPlace(PlaceObservation p) {
		places.putIfAbsent(p.placeId(), p);
	}

	public PlaceObservation place(String placeId) {
		return places.get(placeId);
	}

	public List<Accepted> accepted() {
		return List.copyOf(accepted);
	}

	public void accept(Accepted a) {
		accepted.add(a);
	}

	/** findPlaces에 쓴 검색어 (재조사 때 같은 검색어를 반복하지 않게 알려 준다) */
	public void addQuery(String query) {
		if (query != null && !query.isBlank() && !queries.contains(query.strip())) {
			queries.add(query.strip());
		}
	}

	public List<String> queries() {
		return List.copyOf(queries);
	}

	public boolean submitted() {
		return submitted;
	}

	public void markSubmitted() {
		submitted = true;
	}

	public int incrementPhotoChecks() {
		return ++photoChecks;
	}

	static String normalize(String s) {
		return s == null ? "" : s.replaceAll("\\s+", "").toLowerCase();
	}

}
