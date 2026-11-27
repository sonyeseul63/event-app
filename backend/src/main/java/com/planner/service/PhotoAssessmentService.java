package com.planner.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.support.ToolCallbacks;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;

import com.planner.config.PromptConfig;
import com.planner.domain.Enums.Category;
import com.planner.service.external.ImageFetcher;
import com.planner.service.external.ToolResult;

import tools.jackson.databind.json.JsonMapper;

/**
 * 사진 취향 판단 (§8.3, P0 V1). 사진은 서버에서 내려받아 비전 모델에 넘기고 저장하지 않는다.
 * 결과는 reportVisualFit Tool 인자로 받는다 (구조화 결과 채널, D4).
 */
@Service
public class PhotoAssessmentService {

	public static final int MAX_IMAGES = 4;

	private final ChatModel chatModel;

	private final ImageFetcher images;

	private final PromptConfig prompts;

	private final JsonMapper json;

	public PhotoAssessmentService(ChatModel chatModel, ImageFetcher images, PromptConfig prompts, JsonMapper json) {
		this.chatModel = chatModel;
		this.images = images;
		this.prompts = prompts;
		this.json = json;
	}

	public record Assessment(String clause,
			@ToolParam(description = "MATCH | MISMATCH | UNKNOWN") String verdict, String evidenceSummary) {
	}

	public record Report(List<Assessment> assessments, String overallSummary) {
	}

	public static class Reporter {

		@Tool(description = "사진 판단 결과 보고")
		public void reportVisualFit(List<Assessment> assessments, String overallSummary) {
		}

	}

	public ToolResult<Report> assess(Category category, List<String> photoUrls, List<String> clauses) {
		List<Media> media = new ArrayList<>();
		for (String url : photoUrls) {
			if (media.size() == MAX_IMAGES) {
				break;
			}
			ImageFetcher.Image img = images.fetch(url);
			if (img != null) {
				media.add(Media.builder().mimeType(MimeType.valueOf(img.mimeType())).data(img.bytes()).build());
			}
		}
		if (media.isEmpty()) {
			return ToolResult.failure("VISION", "NO_IMAGES", "No usable photos");
		}
		String text = prompts.render("photo",
				Map.of("category", category.name(), "clauses", String.join("\n", clauses.stream().map(c -> "- " + c).toList())));
		var options = ToolCallingChatOptions.builder().toolCallbacks(ToolCallbacks.from(new Reporter())).build();
		ChatResponse res = chatModel.call(new Prompt(List.of(UserMessage.builder().text(text).media(media).build()), options));
		var calls = res.getResult().getOutput().getToolCalls();
		if (calls.isEmpty()) {
			return ToolResult.failure("VISION", "NO_ASSESSMENT", "Model did not report an assessment");
		}
		try {
			return ToolResult.success("VISION", json.readValue(calls.get(0).arguments(), Report.class));
		}
		catch (RuntimeException e) {
			return ToolResult.failure("VISION", "PARSE_CHANGED", "Unsupported assessment format");
		}
	}

}
