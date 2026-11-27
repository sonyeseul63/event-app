package com.planner.service.external;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 외부 GET + JSON. 오류는 코드로만 바꾸고 제공자 원문·키는 노출하지 않는다. */
public class HttpJson {

	private static final Logger log = LoggerFactory.getLogger(HttpJson.class);

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpClient client = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(5))
		.followRedirects(HttpClient.Redirect.NEVER)
		.build();

	private final Duration timeout;

	public HttpJson(Duration timeout) {
		this.timeout = timeout;
	}

	public ToolResult<JsonNode> get(String source, String baseUrl, Map<String, String> params,
			Map<String, String> headers) {
		String query = params.entrySet()
			.stream()
			.map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
			.collect(Collectors.joining("&"));
		HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(query.isEmpty() ? baseUrl : baseUrl + "?" + query))
			.timeout(timeout)
			.GET();
		headers.forEach(b::header);
		long started = System.currentTimeMillis();
		try {
			HttpResponse<String> r = client.send(b.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
			log.debug("{} GET {} -> {} ({}ms)", source, UrlSanitizer.withoutQuery(baseUrl), r.statusCode(),
					System.currentTimeMillis() - started);
			if (r.statusCode() != 200) {
				String code = switch (r.statusCode()) {
					case 400 -> "INVALID_INPUT";
					case 401, 403 -> "ACCESS_RESTRICTED";
					case 404 -> "NOT_FOUND";
					case 429 -> "RATE_LIMIT";
					default -> "API_ERROR";
				};
				return ToolResult.failure(source, code, "Provider request failed (HTTP " + r.statusCode() + ")");
			}
			return ToolResult.success(source, JSON.readTree(r.body()));
		}
		catch (HttpTimeoutException e) {
			return ToolResult.failure(source, "TIMEOUT", "Provider did not respond in time");
		}
		catch (IOException e) {
			return ToolResult.failure(source, "API_ERROR", "Provider response unavailable");
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return ToolResult.failure(source, "CANCELLED", "Request interrupted");
		}
		catch (RuntimeException e) {
			return ToolResult.failure(source, "PARSE_CHANGED", "Unsupported provider response");
		}
	}

}
