package com.planner.config;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.springframework.ai.chat.prompt.PromptTemplate;
import org.springframework.ai.template.st.StTemplateRenderer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;

/**
 * Prompt 관리 (F1201). 프롬프트 원문은 resources/prompts/*.st 에 두고 코드에는 변수만 넘긴다.
 * 변수 구분자는 &lt; &gt; 를 쓴다 (프롬프트 안의 중괄호와 충돌하지 않도록).
 */
@Configuration
public class PromptConfig {

	private final Map<String, String> templates;

	public PromptConfig(@Value("classpath:prompts/intent-system.st") Resource intent,
			@Value("classpath:prompts/research-system.st") Resource research,
			@Value("classpath:prompts/photo-assess.st") Resource photo,
			@Value("classpath:prompts/reply-system.st") Resource reply) {
		this.templates = Map.of("intent", read(intent), "research", read(research), "photo", read(photo), "reply",
				read(reply));
	}

	public String render(String name, Map<String, Object> variables) {
		String template = templates.get(name);
		if (template == null) {
			throw new IllegalArgumentException("Unknown prompt: " + name);
		}
		return PromptTemplate.builder()
			.renderer(StTemplateRenderer.builder().startDelimiterToken('<').endDelimiterToken('>').build())
			.template(template)
			.variables(variables)
			.build()
			.render();
	}

	private static String read(Resource r) {
		try {
			return r.getContentAsString(StandardCharsets.UTF_8);
		}
		catch (IOException e) {
			throw new UncheckedIOException(e);
		}
	}

}
