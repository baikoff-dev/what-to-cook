package io.github.baikoff.whattocook.food.config;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

@Validated
@ConfigurationProperties("app.food-assistant")
public class FoodAssistantProperties {
	private boolean enabled;
	@NotBlank
	private String baseUrl = "http://127.0.0.1:11434";
	@NotBlank
	private String model = "qwen3.5:9b-q4_K_M";
	private Duration requestTimeout = Duration.ofSeconds(180);

	public boolean isEnabled() { return enabled; }
	public void setEnabled(boolean enabled) { this.enabled = enabled; }
	public String getBaseUrl() { return baseUrl; }
	public void setBaseUrl(String baseUrl) { this.baseUrl = baseUrl; }
	public String getModel() { return model; }
	public void setModel(String model) { this.model = model; }
	public Duration getRequestTimeout() { return requestTimeout; }
	public void setRequestTimeout(Duration requestTimeout) { this.requestTimeout = requestTimeout; }

	@AssertTrue(message = "Укажи HTTP-адрес Ollama без логина, пароля, параметров и фрагмента")
	public boolean isBaseUrlValid() {
		try {
			var uri = URI.create(baseUrl);
			return ("http".equals(uri.getScheme()) || "https".equals(uri.getScheme()))
					&& uri.getHost() != null && uri.getUserInfo() == null
					&& uri.getQuery() == null && uri.getFragment() == null;
		} catch (RuntimeException exception) {
			return false;
		}
	}

	@AssertTrue(message = "Время ожидания Ollama должно быть больше нуля и не больше пяти минут")
	public boolean isRequestTimeoutValid() {
		return requestTimeout != null && requestTimeout.compareTo(Duration.ZERO) > 0
				&& requestTimeout.compareTo(Duration.ofMinutes(5)) <= 0;
	}
}
