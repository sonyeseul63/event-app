package com.planner.planner;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.model.tool.ToolExecutionResult;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.stereotype.Component;

import com.planner.config.PlannerProperties;
import com.planner.config.PromptConfig;
import com.planner.domain.ConstraintState;
import com.planner.domain.Enums.Category;
import com.planner.service.PhotoAssessmentService;
import com.planner.service.PlaceSearchService;
import com.planner.service.RouteService;
import com.planner.service.WebSearchService;
import com.planner.tool.PhotoTool;
import com.planner.tool.PlaceTool;
import com.planner.tool.RecommendationTool;
import com.planner.tool.RouteTool;
import com.planner.tool.WebSearchTool;

/**
 * ④ 카테고리 조사 (다중 Tool 연쇄 호출, F1204). 서버가 루프·한도·종료를 통제하고(D3), LLM은 다음 Tool만 고른다.
 * findPlaces → assessPhotos/travelTime/searchWeb → submitRecommendations 순으로 앞 결과가 다음 입력이 된다.
 */
@Component
public class CategoryResearchPlanner {

	private final ChatModel chatModel;

	private final ToolCallingManager toolCallingManager;

	private final PromptConfig prompts;

	private final PlannerProperties properties;

	private final ObservationRegistry observations;

	private final PlaceSearchService places;

	private final PhotoAssessmentService photos;

	private final WebSearchService web;

	private final RouteService routes;

	public CategoryResearchPlanner(ChatModel chatModel, ToolCallingManager toolCallingManager, PromptConfig prompts,
			PlannerProperties properties, ObservationRegistry observations, PlaceSearchService places,
			PhotoAssessmentService photos, WebSearchService web, RouteService routes) {
		this.chatModel = chatModel;
		this.toolCallingManager = toolCallingManager;
		this.prompts = prompts;
		this.properties = properties;
		this.observations = observations;
		this.places = places;
		this.photos = photos;
		this.web = web;
		this.routes = routes;
	}

	public ResearchState research(RunContext ctx, Category category, Set<String> alsoExclude) {
		return research(ctx, category, alsoExclude, ResearchAttempt.initial(ctx.constraints()));
	}

	/** @param attempt 검색 범위. 재조사면 중심 좌표와 지시문이 바뀐다 (검증 규칙은 같다) */
	public ResearchState research(RunContext ctx, Category category, Set<String> alsoExclude, ResearchAttempt attempt) {
		ConstraintState c = ctx.constraints();
		Set<String> excluded = new HashSet<>(c.excludedPlaces().getOrDefault(category, List.of()));
		excluded.addAll(alsoExclude);
		ResearchState state = new ResearchState(category, excluded);
		int serpLimit = properties.serpapi().maxCallsPerRun();
		var options = ToolCallingChatOptions.builder()
			.toolCallbacks(ToolCallbacks.from(new PlaceTool(places, ctx, state, attempt.center(), attempt.maxDistanceM(), c.meetingPlace(),
						serpLimit),
					new PhotoTool(photos, ctx, state), new WebSearchTool(web, ctx, state, serpLimit),
					new RouteTool(routes, ctx, state, c.meetingPlace(), c.travelMode()),
					new RecommendationTool(ctx, state, hasPreferences(c, category))))
			.build();
		Map<String, Object> vars = new java.util.HashMap<>(variables(c, category, excluded));
		vars.put("attempt", attempt.instruction());
		String system = prompts.render("research", vars);
		Observation.createNotStarted("planner.research", observations)
			.lowCardinalityKeyValue("category", category.name())
			.lowCardinalityKeyValue("attempt", attempt.strategy().name())
			.highCardinalityKeyValue("run.id", ctx.runId())
			.observe(() -> loop(ctx, state, new Prompt(List.of(new SystemMessage(system), new UserMessage("조사를 시작해.")),
					options), options));
		return state;
	}

	private void loop(RunContext ctx, ResearchState state, Prompt prompt, ToolCallingChatOptions options) {
		int maxRounds = properties.agent().maxRoundsPerCategory();
		int maxToolCalls = properties.agent().maxToolCallsPerCategory();
		int toolCalls = 0;
		for (int round = 1; round <= maxRounds && !ctx.shouldStop(); round++) {
			ChatResponse res = chatModel.call(prompt);
			if (!res.hasToolCalls()) {
				return;
			}
			toolCalls += res.getResult().getOutput().getToolCalls().size();
			if (toolCalls > maxToolCalls) {
				return;
			}
			ToolExecutionResult r = toolCallingManager.executeToolCalls(prompt, res);
			if (state.submitted()) {
				return;
			}
			prompt = new Prompt(r.conversationHistory(), options);
		}
	}

	/** 이 카테고리(또는 공통)에 사용자가 말한 취향이 있으면 사진 판단으로 일치 단계를 매긴다 */
	static boolean hasPreferences(ConstraintState c, Category category) {
		return !c.preferences().getOrDefault(category.name(), List.of()).isEmpty()
				|| !c.preferences().getOrDefault(ConstraintState.COMMON, List.of()).isEmpty();
	}

	static Map<String, Object> variables(ConstraintState c, Category category, Set<String> excluded) {
		List<String> prefs = new java.util.ArrayList<>(c.preferences().getOrDefault(category.name(), List.of()));
		prefs.addAll(c.preferences().getOrDefault(ConstraintState.COMMON, List.of()));
		List<String> hard = new java.util.ArrayList<>(c.hardConstraints().getOrDefault(category.name(), List.of()));
		hard.addAll(c.hardConstraints().getOrDefault(ConstraintState.COMMON, List.of()));
		return Map.of("label", label(category), "keyword", keyword(category), "meetingPlace",
				c.meetingPlace() == null ? "(미정)" : c.meetingPlace().name(), "appointmentAt",
				c.appointmentAt() == null ? "(미정)" : c.appointmentAt().toLocalDateTime().toString(), "preferences",
				prefs.isEmpty() ? "(없음)" : String.join(", ", prefs), "hardConstraints",
				hard.isEmpty() ? "(없음)" : String.join(", ", hard), "excluded",
				excluded.isEmpty() ? "(없음)" : String.join(", ", excluded));
	}

	static String label(Category c) {
		return switch (c) {
			case FLOWER -> "꽃다발";
			case CAKE -> "케이크";
			case RESTAURANT -> "식당";
		};
	}

	/** 첫 조사의 기본 키워드 (재조사 대체 키워드 목록의 첫 번째와 같다) */
	static String keyword(Category c) {
		return ResearchAttempt.KEYWORDS.get(c).get(0);
	}

}
