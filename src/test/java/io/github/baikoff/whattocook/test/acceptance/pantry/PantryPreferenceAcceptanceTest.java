package io.github.baikoff.whattocook.test.acceptance.pantry;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

class PantryPreferenceAcceptanceTest extends AbstractIntegrationTest {

	private static final String RECIPE_NAME = "Картофель, запечённый в духовке";

	@Test
	@DisplayName("API базовой кладовой возвращает продукты по умолчанию")
	void pantryPageShowsDefaultIngredients() throws IOException, InterruptedException {
		var response = get("/api/pantry");

		assertThat(response.statusCode()).isEqualTo(200);
		assertThat(response.body())
				.contains("\"selectedIngredientNames\":[\"Вода\",\"Растительное масло\",\"Соль\"]");
	}

	@Test
	@DisplayName("Пользователь может изменить состав базовой кладовой")
	void pantrySettingsCanBeChanged() throws IOException, InterruptedException {
		try {
			var saveResponse = requestJson("PUT", "/api/pantry", pantryJson("Вода", "Соль"));
			var pageResponse = get("/api/pantry");

			assertThat(saveResponse.statusCode()).isEqualTo(200);
			assertThat(pageResponse.statusCode()).isEqualTo(200);
			assertThat(pageResponse.body())
					.contains("\"selectedIngredientNames\":[\"Вода\",\"Соль\"]");
		} finally {
			requestJson("PUT", "/api/pantry", pantryJson("Вода", "Растительное масло", "Соль"));
		}
	}

	@Test
	@DisplayName("Подбор автоматически учитывает продукты из базовой кладовой")
	void matchingPageCountsPantryIngredients() throws IOException, InterruptedException {
		var potatoId = ingredientIds("Картофель").getFirst();

		var response = get("/api/recipe-matches?ingredientIds=" + potatoId);

		assertThat(response.statusCode()).isEqualTo(200);
		assertPantryMatch(response.body());
	}

	@Test
	@DisplayName("Помощник автоматически учитывает продукты из базовой кладовой")
	void assistantCountsPantryIngredients() throws IOException, InterruptedException {
		var potatoId = ingredientIds("Картофель").getFirst();

		var response = requestJson(
				"POST",
				"/api/assistant/recommendations",
				"{\"mode\":\"PREFERENCES\",\"ingredientIds\":[" + potatoId
						+ "],\"goal\":\"USE_PRODUCTS\"}");

		assertThat(response.statusCode()).isEqualTo(200);
		assertPantryMatch(response.body());
	}

	private void assertPantryMatch(String responseBody) {
		assertThat(responseBody)
				.contains(RECIPE_NAME)
				.contains("\"matchPercentage\":60")
				.contains("\"matchedIngredientCount\":3")
				.contains("\"requiredIngredientCount\":5")
				.contains("\"pantryIngredientNames\":[\"Растительное масло\",\"Соль\"]");
	}

	private String pantryJson(String... ingredientNames) {
		var ids = ingredientIds(ingredientNames);
		return "{\"ingredientIds\":" + ids + "}";
	}

	private HttpResponse<String> requestJson(String method, String path, String body)
			throws IOException, InterruptedException {
		var request = HttpRequest.newBuilder()
				.uri(URI.create("http://127.0.0.1:" + port + path))
				.header("Content-Type", "application/json")
				.method(method, HttpRequest.BodyPublishers.ofString(body))
				.build();
		return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
	}
}
