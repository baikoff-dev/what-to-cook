package io.github.baikoff.whattocook.test.acceptance.shopping;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;
import io.github.baikoff.whattocook.shopping.repository.ShoppingListItemRepository;
import io.github.baikoff.whattocook.shopping.service.ShoppingListService;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import tools.jackson.databind.ObjectMapper;

class ShoppingListConcurrencyAcceptanceTest extends AbstractIntegrationTest {

	@Autowired
	private DataSource dataSource;

	@Autowired
	private ShoppingListService shoppingListService;

	@Autowired
	private ShoppingListItemRepository shoppingListItemRepository;

	@BeforeEach
	@AfterEach
	void clearShoppingList() {
		shoppingListItemRepository.deleteAllInBatch();
	}

	@Test
	@DisplayName("Два одновременных добавления сохраняют суммарное количество покупок")
	void concurrentAdditionsPreserveTotalAmount() throws Exception {
		var itemId = shoppingListService.addManualItem(
				"Картофель", BigDecimal.ONE, MeasurementUnit.GRAM).getFirst().id();

		try (var blocker = dataSource.getConnection()) {
			blocker.setAutoCommit(false);
			try (var lock = blocker.prepareStatement(
					"SELECT id FROM shopping_list_items WHERE id = ? FOR UPDATE")) {
				lock.setLong(1, itemId);
				try (var rows = lock.executeQuery()) {
					assertThat(rows.next()).isTrue();
				}
			}

			addTwiceWhileLocked(blocker);
		}
		assertPotatoAmount("3");
	}

	@Test
	@DisplayName("Два одновременных добавления в пустой список создают одну позицию с общим количеством")
	void concurrentFirstAdditionsPreserveTotalAmount() throws Exception {
		try (var blocker = dataSource.getConnection()) {
			blocker.setAutoCommit(false);
			try (var lock = blocker.createStatement()) {
				lock.execute("LOCK TABLE shopping_list_items IN EXCLUSIVE MODE");
			}
			addTwiceWhileLocked(blocker);
		}
		assertPotatoAmount("2");
	}

	private void assertPotatoAmount(String expectedAmount) throws Exception {
		var response = get("/api/shopping-list");
		assertThat(response.statusCode()).isEqualTo(200);
		var items = new ObjectMapper().readTree(response.body()).path("items").valueStream().toList();
		assertThat(items).singleElement().satisfies(item -> {
			assertThat(item.path("ingredientName").asText()).isEqualTo("Картофель");
			assertThat(item.path("unit").asText()).isEqualTo("г");
			assertThat(item.path("amount").asText())
					.as("Должно сохраниться суммарное количество обоих добавлений")
					.isEqualTo(expectedAmount);
		});
	}

	private void addTwiceWhileLocked(Connection blocker) throws Exception {
		try (var client = HttpClient.newHttpClient()) {
			var firstRequest = client.sendAsync(addPotatoRequest(), HttpResponse.BodyHandlers.ofString());
			var secondRequest = client.sendAsync(addPotatoRequest(), HttpResponse.BodyHandlers.ofString());
			try {
				awaitTwoBlockedRequests(blocker);
			} finally {
				blocker.rollback();
			}
			assertThat(firstRequest.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(201);
			assertThat(secondRequest.get(10, TimeUnit.SECONDS).statusCode()).isEqualTo(201);
		}
	}

	private HttpRequest addPotatoRequest() {
		return HttpRequest.newBuilder()
				.uri(URI.create("http://127.0.0.1:" + port + "/api/shopping-list/items"))
				.timeout(Duration.ofSeconds(15))
				.header("Content-Type", "application/json")
				.POST(HttpRequest.BodyPublishers.ofString(
						"{\"ingredientName\":\"Картофель\",\"amount\":1,\"unit\":\"GRAM\"}"))
				.build();
	}

	private void awaitTwoBlockedRequests(Connection connection) throws SQLException, InterruptedException {
		var deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
		int blockedRequests;
		do {
			try (var query = connection.createStatement()) {
				query.execute("SELECT pg_stat_clear_snapshot()");
				try (var rows = query.executeQuery("""
							SELECT COUNT(*) FROM pg_stat_activity
							WHERE datname = current_database()
							  AND cardinality(pg_blocking_pids(pid)) > 0
							  AND query ILIKE '%shopping_list_items%'
							""")) {
					rows.next();
					blockedRequests = rows.getInt(1);
				}
			}
			if (blockedRequests >= 2) {
				return;
			}
			Thread.sleep(25);
		} while (System.nanoTime() < deadline);
		assertThat(blockedRequests)
				.as("Оба HTTP-запроса должны одновременно дойти до заблокированной записи")
				.isGreaterThanOrEqualTo(2);
	}
}
