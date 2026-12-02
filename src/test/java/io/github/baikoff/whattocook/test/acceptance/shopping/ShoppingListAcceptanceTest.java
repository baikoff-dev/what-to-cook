package io.github.baikoff.whattocook.test.acceptance.shopping;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

class ShoppingListAcceptanceTest extends AbstractIntegrationTest {

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Test
	@DisplayName("Обязательные продукты рецепта добавляются в список покупок на выбранное количество порций")
	void addsRequiredRecipeIngredientsForSelectedServings() throws IOException, InterruptedException {
		var recipe = recipeCatalogService.getCatalog().stream()
				.filter(item -> item.nameRu().equals("Жареный рис с яйцом"))
				.findFirst()
				.orElseThrow();

		var addResponse = postJson(
				"/api/shopping-list/recipes/" + recipe.id(),
				"{\"servings\":8}");
		var listResponse = get("/api/shopping-list");

		assertThat(addResponse.statusCode()).isEqualTo(201);
		assertThat(addResponse.headers().firstValue("Location")).contains("/api/shopping-list");
		assertThat(listResponse.statusCode()).isEqualTo(200);
		assertThat(listResponse.headers().firstValue("Content-Type").orElse(""))
				.startsWith("application/json");

		var items = objectMapper.readTree(listResponse.body()).path("items");
		assertThat(items).hasSize(4);
		assertThat(items.valueStream()
				.map(item -> item.path("ingredientName").asText()
						+ "|" + item.path("amount").asText()
						+ "|" + item.path("unit").asText())
				.toList())
				.containsExactlyInAnyOrder(
						"Арахисовое масло|4|ст. л.",
						"Куриное яйцо|8|шт.",
						"Готовый белый рис|6|стакан",
						"Зелёный лук|8|шт.");
		assertThat(items.valueStream())
				.allMatch(item -> item.path("id").asLong() > 0)
				.allMatch(item -> !item.path("purchased").asBoolean());
		assertThat(items.toString()).doesNotContain("Кунжутное масло", "Соль");
	}

	private HttpResponse<String> postJson(String path, String body)
			throws IOException, InterruptedException {
		var request = HttpRequest.newBuilder()
				.uri(URI.create("http://127.0.0.1:" + port + path))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(body))
				.build();
		return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
	}
}
