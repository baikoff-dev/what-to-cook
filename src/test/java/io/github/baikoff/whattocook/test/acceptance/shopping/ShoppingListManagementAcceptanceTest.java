package io.github.baikoff.whattocook.test.acceptance.shopping;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.baikoff.whattocook.shopping.repository.ShoppingListItemRepository;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class ShoppingListManagementAcceptanceTest extends AbstractIntegrationTest {

	private final ObjectMapper objectMapper = new ObjectMapper();

	@Autowired
	private ShoppingListItemRepository shoppingListItemRepository;

	@BeforeEach
	void clearShoppingList() {
		shoppingListItemRepository.deleteAllInBatch();
	}

	@Test
	@DisplayName("Позицию можно отметить купленной, вернуть, удалить и очистить весь список")
	void managesShoppingListItems() throws IOException, InterruptedException {
		var recipe = recipeCatalogService.getCatalog().stream()
				.filter(item -> item.nameRu().equals("Жареный рис с яйцом"))
				.findFirst()
				.orElseThrow();

		var addResponse = send(
				"POST",
				"/api/shopping-list/recipes/" + recipe.id(),
				"{\"servings\":4}");
		assertThat(addResponse.statusCode()).isEqualTo(201);

		var addedItems = items(addResponse);
		var managedItem = addedItems.get(0);
		var itemId = managedItem.path("id").asLong();
		assertThat(itemId).isPositive();
		assertThat(managedItem.path("purchased").asBoolean()).isFalse();

		var markPurchasedResponse = send(
				"PUT",
				"/api/shopping-list/items/" + itemId,
				"{\"purchased\":true}");
		assertThat(markPurchasedResponse.statusCode()).isEqualTo(200);
		var purchasedItems = items(get("/api/shopping-list"));
		assertThat(findItem(purchasedItems, itemId).path("purchased").asBoolean()).isTrue();
		assertThat(purchasedItems.get(purchasedItems.size() - 1).path("id").asLong())
				.isEqualTo(itemId);

		var restoreResponse = send(
				"PUT",
				"/api/shopping-list/items/" + itemId,
				"{\"purchased\":false}");
		assertThat(restoreResponse.statusCode()).isEqualTo(200);
		assertThat(findItem(items(restoreResponse), itemId).path("purchased").asBoolean())
				.isFalse();

		var deleteItemResponse = send(
				"DELETE",
				"/api/shopping-list/items/" + itemId,
				null);
		assertThat(deleteItemResponse.statusCode()).isEqualTo(204);
		assertThat(items(get("/api/shopping-list")))
				.noneMatch(item -> item.path("id").asLong() == itemId);

		var clearResponse = send("DELETE", "/api/shopping-list", null);
		assertThat(clearResponse.statusCode()).isEqualTo(204);
		assertThat(items(get("/api/shopping-list"))).isEmpty();
	}

	private java.util.List<JsonNode> items(HttpResponse<String> response) {
		return objectMapper.readTree(response.body()).path("items").valueStream().toList();
	}

	private JsonNode findItem(java.util.List<JsonNode> items, long itemId) {
		return items.stream()
				.filter(item -> item.path("id").asLong() == itemId)
				.findFirst()
				.orElseThrow();
	}

	private HttpResponse<String> send(String method, String path, String body)
			throws IOException, InterruptedException {
		var request = HttpRequest.newBuilder()
				.uri(URI.create("http://127.0.0.1:" + port + path));
		if (body == null) {
			request.method(method, HttpRequest.BodyPublishers.noBody());
		} else {
			request.header("Content-Type", "application/json")
					.method(method, HttpRequest.BodyPublishers.ofString(body));
		}
		return HttpClient.newHttpClient().send(
				request.build(),
				HttpResponse.BodyHandlers.ofString());
	}
}
