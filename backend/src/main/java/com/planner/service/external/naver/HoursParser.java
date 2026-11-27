package com.planner.service.external.naver;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.time.MonthDay;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * naver_maps의 hours / open_state / day_off 문구를 정규식으로 해석한다 (§11.1, D15). LLM에 맡기지 않는다.
 */
public final class HoursParser {

	private static final Pattern CLOSE = Pattern.compile("(\\d{1,2}):(\\d{2})에\\s*영업\\s*종료");

	private static final Pattern OPEN = Pattern.compile("(\\d{1,2}):(\\d{2})에\\s*영업\\s*시작");

	private static final Pattern LAST_ORDER = Pattern.compile("(\\d{1,2}):(\\d{2})에\\s*라스트\\s*오더");

	private static final Pattern WEEKLY_OFF = Pattern.compile("매주\\s*([월화수목금토일](?:요일)?(?:\\s*,\\s*[월화수목금토일](?:요일)?)*)\\s*휴무");

	private static final Pattern DATE_OFF = Pattern.compile("(\\d{1,2})/(\\d{1,2})\\s*휴무");

	private static final Map<Character, DayOfWeek> DAYS = Map.of('월', DayOfWeek.MONDAY, '화', DayOfWeek.TUESDAY, '수',
			DayOfWeek.WEDNESDAY, '목', DayOfWeek.THURSDAY, '금', DayOfWeek.FRIDAY, '토', DayOfWeek.SATURDAY, '일',
			DayOfWeek.SUNDAY);

	private HoursParser() {
	}

	public static OpeningInfo parse(String hours, String openState, String dayOff, String dayOffDescription) {
		String text = String.join(" | ", nz(hours), nz(openState), nz(dayOff), nz(dayOffDescription)).trim();
		LocalTime close = time(CLOSE, text);
		LocalTime open = time(OPEN, text);
		LocalTime lastOrder = time(LAST_ORDER, text);
		boolean allDay = text.contains("24시간 영업");
		boolean closedToday = text.contains("오늘 휴무");
		boolean yearRound = text.contains("연중무휴");
		Set<DayOfWeek> weekly = EnumSet.noneOf(DayOfWeek.class);
		Matcher w = WEEKLY_OFF.matcher(text);
		while (w.find()) {
			// "금요일, 토요일" → 각 토큰의 첫 글자만 요일로 읽는다 ("요일"의 '일'을 일요일로 읽지 않도록)
			for (String token : w.group(1).split(",")) {
				String t = token.trim();
				DayOfWeek day = t.isEmpty() ? null : DAYS.get(t.charAt(0));
				if (day != null) {
					weekly.add(day);
				}
			}
		}
		Set<MonthDay> dates = new HashSet<>();
		Matcher d = DATE_OFF.matcher(text);
		while (d.find()) {
			try {
				dates.add(MonthDay.of(Integer.parseInt(d.group(1)), Integer.parseInt(d.group(2))));
			}
			catch (RuntimeException ignored) {
				// 잘못된 날짜는 무시
			}
		}
		boolean recognized = close != null || open != null || lastOrder != null || allDay || closedToday || yearRound
				|| !weekly.isEmpty() || !dates.isEmpty();
		return new OpeningInfo(open, close, lastOrder, allDay, closedToday, yearRound, weekly, dates,
				text.replaceAll("(\\s*\\|\\s*)+$", ""), recognized);
	}

	private static LocalTime time(Pattern p, String text) {
		Matcher m = p.matcher(text);
		if (!m.find()) {
			return null;
		}
		int h = Integer.parseInt(m.group(1));
		int min = Integer.parseInt(m.group(2));
		// 24:00 이후 표기는 자정 직전으로 취급한다
		if (h >= 24) {
			return LocalTime.of(23, 59);
		}
		return LocalTime.of(h, min);
	}

	private static String nz(String s) {
		return s == null ? "" : s;
	}

}
