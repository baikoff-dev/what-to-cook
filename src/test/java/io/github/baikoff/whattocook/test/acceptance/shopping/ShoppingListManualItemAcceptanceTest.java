package io.github.baikoff.whattocook.test.acceptance.shopping;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.baikoff.whattocook.recipe.repository.IngredientRepository;
import io.github.baikoff.whattocook.shopping.repository.ShoppingListItemRepository;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class ShoppingListManualItemAcceptanceTest extends AbstractIntegrationTest {

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Autowired
	private ShoppingListItemRepository shoppingListItemRepository;

	@Autowired
	private IngredientRepository ingredientRepository;

	@BeforeEach
	void clearShoppingList() {
		shoppingListItemRepository.deleteAllInBatch();
	}

	@AfterEach
	void removeTestData() {
		clearShoppingList();
		ingredientRepository.findByNameRuIgnoreCase("Продукт без рецепта")
				.ifPresent(ingredientRepository::delete);
	}

	@Test
	@DisplayName("Произвольный продукт добавляется вручную и объединяется в совместимых единицах")
	void addsAndMergesManualShoppingListItem() throws IOException, InterruptedException {
		var firstResponse = addItem("Продукт без рецепта", "1.5", "LITER");

		assertThat(firstResponse.statusCode()).isEqualTo(201);
		assertThat(firstResponse.headers().firstValue("Location"))
				.contains("/api/shopping-list");
		assertManualProduct(firstResponse, "1.5", "л");

		var secondResponse = addItem("продукт без рецепта", "500", "MILLILITER");

		assertThat(secondResponse.statusCode()).isEqualTo(201);
		assertManualProduct(secondResponse, "2", "л");
		var persistedList = get("/api/shopping-list");
		assertThat(persistedList.statusCode()).isEqualTo(200);
		assertManualProduct(persistedList, "2", "л");
	}

	@Test
	@DisplayName("Некорректное количество отклоняется без сохранения позиции")
	void rejectsInvalidManualQuantity() throws IOException, InterruptedException {
		assertThat(addItem("Продукт без рецепта", "0", "GRAM").statusCode()).isEqualTo(400);
		assertThat(addItem("Продукт без рецепта", "0.0001", "GRAM").statusCode()).isEqualTo(400);
		assertThat(addItem("Продукт без рецепта", "10000", "KILOGRAM").statusCode()).isEqualTo(400);
		assertThat(items(get("/api/shopping-list"))).isEmpty();
		assertThat(ingredientRepository.findByNameRuIgnoreCase("Продукт без рецепта")).isEmpty();
	}

	private HttpResponse<String> addItem(String ingredientName, String amount, String unit)
			throws IOException, InterruptedException {
		return send(
				"POST",
				"/api/shopping-list/items",
				"""
						{
						  "ingredientName": "%s",
						  "amount": %s,
						  "unit": "%s"
						}
						""".formatted(ingredientName, amount, unit));
	}

	private void assertManualProduct(
			HttpResponse<String> response,
			String expectedAmount,
			String expectedUnit) {
		var products = items(response).stream()
				.filter(item -> item.path("ingredientName").asText()
						.equalsIgnoreCase("Продукт без рецепта"))
				.toList();
		assertThat(products).singleElement().satisfies(item -> {
			assertThat(item.path("amount").asText()).isEqualTo(expectedAmount);
			assertThat(item.path("unit").asText()).isEqualTo(expectedUnit);
			assertThat(item.path("purchased").asBoolean()).isFalse();
		});
	}

	private List<JsonNode> items(HttpResponse<String> response) {
		return objectMapper.readTree(response.body()).path("items").valueStream().toList();
	}

	private HttpResponse<String> send(String method, String path, String body)
			throws IOException, InterruptedException {
		var request = HttpRequest.newBuilder()
				.uri(URI.create("http://127.0.0.1:" + port + path))
				.header("Content-Type", "application/json")
				.method(method, HttpRequest.BodyPublishers.ofString(body))
				.build();
		return HttpClient.newHttpClient().send(
				request,
				HttpResponse.BodyHandlers.ofString());
	}
}
