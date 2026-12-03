package io.github.baikoff.whattocook.test.acceptance.shopping;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.baikoff.whattocook.shopping.repository.ShoppingListItemRepository;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class ShoppingListAggregationAcceptanceTest extends AbstractIntegrationTest {

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Autowired
	private ShoppingListItemRepository shoppingListItemRepository;

	@BeforeEach
	void clearShoppingList() {
		shoppingListItemRepository.deleteAllInBatch();
	}

	@Test
	@DisplayName("Одинаковые продукты объединяются с пересчётом совместимых единиц")
	void combinesSameIngredientsUsingCompatibleUnits() throws IOException, InterruptedException {
		addRecipe("Картофель, запечённый в духовке", 3);
		var response = addRecipe("Белорусские драники", 4);

		var potatoes = findByIngredient(items(response), "Картофель");
		assertThat(potatoes).singleElement().satisfies(item -> {
			assertThat(item.path("amount").asText()).isEqualTo("1.7");
			assertThat(item.path("unit").asText()).isEqualTo("кг");
			assertThat(item.path("purchased").asBoolean()).isFalse();
		});

		var garlic = findByIngredient(items(response), "Чеснок");
		assertThat(garlic).singleElement().satisfies(item -> {
			assertThat(item.path("amount").asText()).isEqualTo("5");
			assertThat(item.path("unit").asText()).isEqualTo("зубчик");
		});
	}

	@Test
	@DisplayName("Новое количество не считается купленным, а при возврате объединяется с остатком")
	void keepsNewRequirementUnpurchasedAndMergesReturnedItem()
			throws IOException, InterruptedException {
		var firstResponse = addRecipe("Картофель, запечённый в духовке", 3);
		var purchasedPotato = findByIngredient(items(firstResponse), "Картофель").getFirst();
		var purchasedItemId = purchasedPotato.path("id").asLong();

		updatePurchased(purchasedItemId, true);
		var secondResponse = addRecipe("Белорусские драники", 4);

		var separatedPotatoes = findByIngredient(items(secondResponse), "Картофель");
		assertThat(separatedPotatoes).hasSize(2);
		assertThat(separatedPotatoes)
				.anySatisfy(item -> {
					assertThat(item.path("amount").asText()).isEqualTo("700");
					assertThat(item.path("unit").asText()).isEqualTo("г");
					assertThat(item.path("purchased").asBoolean()).isTrue();
				})
				.anySatisfy(item -> {
					assertThat(item.path("amount").asText()).isEqualTo("1");
					assertThat(item.path("unit").asText()).isEqualTo("кг");
					assertThat(item.path("purchased").asBoolean()).isFalse();
				});

		var restoreResponse = updatePurchased(purchasedItemId, false);
		var restoredPotatoes = findByIngredient(items(restoreResponse), "Картофель");
		assertThat(restoredPotatoes).singleElement().satisfies(item -> {
			assertThat(item.path("amount").asText()).isEqualTo("1.7");
			assertThat(item.path("unit").asText()).isEqualTo("кг");
			assertThat(item.path("purchased").asBoolean()).isFalse();
		});
	}

	private HttpResponse<String> addRecipe(String recipeName, int servings)
			throws IOException, InterruptedException {
		var recipe = recipeCatalogService.getCatalog().stream()
				.filter(item -> item.nameRu().equals(recipeName))
				.findFirst()
				.orElseThrow();
		return send(
				"POST",
				"/api/shopping-list/recipes/" + recipe.id(),
				"{\"servings\":" + servings + "}");
	}

	private HttpResponse<String> updatePurchased(long itemId, boolean purchased)
			throws IOException, InterruptedException {
		return send(
				"PUT",
				"/api/shopping-list/items/" + itemId,
				"{\"purchased\":" + purchased + "}");
	}

	private List<JsonNode> items(HttpResponse<String> response) {
		assertThat(response.statusCode()).isIn(200, 201);
		return objectMapper.readTree(response.body()).path("items").valueStream().toList();
	}

	private List<JsonNode> findByIngredient(List<JsonNode> items, String ingredientName) {
		return items.stream()
				.filter(item -> item.path("ingredientName").asText().equals(ingredientName))
				.toList();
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
