package io.github.baikoff.whattocook.test.assistant;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.LinkedHashSet;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.random.RandomGenerator;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

@Import(SurpriseRecommendationAcceptanceTest.DeterministicRandomConfiguration.class)
class SurpriseRecommendationAcceptanceTest extends AbstractIntegrationTest {

	private static final Pattern RECIPE_ID = Pattern.compile("\"id\":(\\d+)");

	@Test
	@DisplayName("Повторный запрос «Не знаю, предложи сам» предлагает другой набор блюд")
	void repeatedSurpriseRequestsOfferDifferentRecipeSets() throws IOException, InterruptedException {
		var firstResponse = requestSurpriseRecommendations();
		var secondResponse = requestSurpriseRecommendations();

		assertThat(firstResponse.statusCode()).isEqualTo(200);
		assertThat(secondResponse.statusCode()).isEqualTo(200);

		var firstRecipeIds = extractRecipeIds(firstResponse.body());
		var secondRecipeIds = extractRecipeIds(secondResponse.body());

		assertThat(firstRecipeIds).hasSize(3);
		assertThat(secondRecipeIds).hasSize(3);
		assertThat(secondRecipeIds).isNotEqualTo(firstRecipeIds);
	}

	private HttpResponse<String> requestSurpriseRecommendations() throws IOException, InterruptedException {
		var request = HttpRequest.newBuilder()
				.uri(URI.create("http://127.0.0.1:" + port + "/api/assistant/recommendations"))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString("{\"mode\":\"SURPRISE\"}"))
				.build();
		return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
	}

	private Set<Long> extractRecipeIds(String responseBody) {
		var recipeIds = new LinkedHashSet<Long>();
		var matcher = RECIPE_ID.matcher(responseBody);
		while (matcher.find()) {
			recipeIds.add(Long.parseLong(matcher.group(1)));
		}
		return recipeIds;
	}

	@TestConfiguration(proxyBeanMethods = false)
	static class DeterministicRandomConfiguration {

		@Bean
		@Primary
		RandomGenerator deterministicRecommendationRandomGenerator() {
			return new Random(42L);
		}
	}
}
