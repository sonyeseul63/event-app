package com.planner.service.external;

import java.net.InetAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Set;

import org.springframework.stereotype.Component;

/**
 * 사진 판단용 이미지 다운로드 (§8.3). 허용 호스트 + 공인 IP + 크기·형식 검사. 내려받은 바이트는 저장하지 않는다.
 * 기존 Python visual.fetch_image 규칙을 이식했다.
 */
@Component
public class ImageFetcher {

	static final Set<String> ALLOWED_ROOTS = Set.of("pstatic.net", "kakaocdn.net", "daumcdn.net");

	static final int MAX_BYTES = 5 * 1024 * 1024;

	private final HttpClient client = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(5))
		.followRedirects(HttpClient.Redirect.NEVER)
		.build();

	public record Image(byte[] bytes, String mimeType) {
	}

	public Image fetch(String url) {
		try {
			URI uri = URI.create(url);
			if (!"https".equals(uri.getScheme()) || !allowedHost(uri.getHost()) || uri.getUserInfo() != null) {
				return null;
			}
			for (InetAddress a : InetAddress.getAllByName(uri.getHost())) {
				if (a.isLoopbackAddress() || a.isSiteLocalAddress() || a.isLinkLocalAddress() || a.isAnyLocalAddress()) {
					return null;
				}
			}
			HttpResponse<byte[]> r = client.send(HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).build(),
					HttpResponse.BodyHandlers.ofByteArray());
			byte[] b = r.body();
			String mime = mime(b);
			return r.statusCode() == 200 && b.length <= MAX_BYTES && mime != null ? new Image(b, mime) : null;
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return null;
		}
		catch (Exception e) {
			return null;
		}
	}

	static boolean allowedHost(String host) {
		if (host == null) {
			return false;
		}
		return ALLOWED_ROOTS.stream().anyMatch(root -> host.equals(root) || host.endsWith("." + root));
	}

	static String mime(byte[] b) {
		if (b == null) {
			return null;
		}
		if (b.length > 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8 && (b[2] & 0xff) == 0xff) {
			return "image/jpeg";
		}
		if (b.length > 8 && (b[0] & 0xff) == 0x89 && b[1] == 'P' && b[2] == 'N' && b[3] == 'G') {
			return "image/png";
		}
		if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[8] == 'W' && b[9] == 'E') {
			return "image/webp";
		}
		return null;
	}

}
