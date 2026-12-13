package io.github.baikoff.whattocook.product.translation;

import java.net.URI;
import java.time.Duration;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("app.nutrition.translation")
public record ProductTranslationProperties(
		@DefaultValue("http://127.0.0.1:11434") String baseUrl,
		@DefaultValue("qwen3.5:9b-q4_K_M") String model,
		@DefaultValue("8") int batchSize,
		@DefaultValue("100") int maxProducts,
		@DefaultValue("180s") Duration requestTimeout) {
	public ProductTranslationProperties {
		var uri = URI.create(baseUrl);
		if (!Set.of("http", "https").contains(uri.getScheme())
				|| !Set.of("localhost", "127.0.0.1", "[::1]").contains(uri.getHost() == null ? "" : uri.getHost())
				|| uri.getUserInfo() != null || uri.getRawQuery() != null || uri.getFragment() != null
				|| (uri.getPath() != null && !uri.getPath().isEmpty() && !uri.getPath().equals("/"))
				|| model == null || model.isBlank() || model.length() > 200
				|| batchSize < 1 || batchSize > 16 || maxProducts < 1 || maxProducts > 100_000
				|| requestTimeout == null || requestTimeout.compareTo(Duration.ofSeconds(1)) < 0
				|| requestTimeout.compareTo(Duration.ofMinutes(10)) > 0) {
			throw new IllegalArgumentException("Некорректные настройки локального перевода продуктов");
		}
	}
}
