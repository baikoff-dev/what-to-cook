package io.github.baikoff.whattocook.test.acceptance.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;
import io.github.baikoff.whattocook.shopping.service.ShoppingListService;
import io.github.baikoff.whattocook.telegram.polling.TelegramLongPollingRunner;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import tools.jackson.databind.ObjectMapper;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TelegramManualShoppingItemAcceptanceTest extends AbstractIntegrationTest {

	private static final FakeTelegramApi API = new FakeTelegramApi();

	@Autowired
	private TelegramLongPollingRunner pollingRunner;

	@Autowired
	private ShoppingListService shoppingListService;

	@DynamicPropertySource
	static void telegramProperties(DynamicPropertyRegistry registry) {
		registry.add("app.telegram.enabled", () -> true);
		registry.add("app.telegram.token", () -> "test-token");
		registry.add("app.telegram.allowed-user-ids", () -> "42");
		registry.add("app.telegram.api-base-url", API::baseUrl);
	}

	@AfterAll
	void cleanup() {
		pollingRunner.stop();
		API.server.stop(0);
		shoppingListService.clear();
	}

	@Test
	@DisplayName("Кнопка добавления в Telegram ведёт через название и количество к сохранению продукта")
	void addsProductThroughTelegramDialog() throws InterruptedException {
		shoppingListService.clear();
		API.released.set(true);

		assertThat(API.initialMessage.await(5, TimeUnit.SECONDS)).isTrue();
		assertThat(API.messages.getFirst().contains("\"callback_data\":\"SHOPPING_ADD\""))
				.as("Даже пустой список покупок должен предлагать кнопку «Добавить продукт»")
				.isTrue();
		assertThat(API.savedMessage.await(5, TimeUnit.SECONDS))
				.as("После ввода названия, количества и единицы бот должен показать обновлённый список")
				.isTrue();
		assertThat(shoppingListService.getList()).singleElement().satisfies(item -> {
			assertThat(item.ingredientName()).isEqualTo("Молоко");
			assertThat(item.amount()).isEqualByComparingTo("1.5");
			assertThat(item.unit()).isEqualTo(MeasurementUnit.LITER);
			assertThat(item.purchased()).isFalse();
		});
	}

	private static final class FakeTelegramApi {
		private final ObjectMapper mapper = new ObjectMapper();
		private final AtomicBoolean released = new AtomicBoolean();
		private final AtomicInteger step = new AtomicInteger();
		private final List<String> messages = new CopyOnWriteArrayList<>();
		private final CountDownLatch initialMessage = new CountDownLatch(1);
		private final CountDownLatch savedMessage = new CountDownLatch(1);
		private final HttpServer server;

		private FakeTelegramApi() {
			try {
				server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
				server.createContext("/bottest-token/getUpdates", this::getUpdates);
				server.createContext("/bottest-token/sendMessage", this::sendMessage);
				server.createContext("/bottest-token/answerCallbackQuery", this::respondSuccess);
				server.start();
			} catch (IOException exception) {
				throw new IllegalStateException("Не удалось запустить тестовый Telegram API", exception);
			}
		}

		private String baseUrl() {
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}

		private void getUpdates(HttpExchange exchange) throws IOException {
			Map<String, Object> update = null;
			if (released.get()) {
				update = switch (step.getAndIncrement()) {
					case 0 -> textUpdate(4501, "/shopping");
					case 1 -> callbackUpdate(4502, "SHOPPING_ADD");
					case 2 -> textUpdate(4503, "Молоко");
					case 3 -> textUpdate(4504, "1,5");
					case 4 -> callbackUpdate(4505, "SHOPPING_UNIT:LITER");
					default -> null;
				};
			}
			respond(exchange, Map.of("ok", true, "result", update == null ? List.of() : List.of(update)));
		}

		private Map<String, Object> textUpdate(long id, String text) {
			return Map.of("update_id", id, "message", Map.of(
					"message_id", id, "from", Map.of("id", 42),
					"chat", Map.of("id", 42, "type", "private"), "text", text));
		}

		private Map<String, Object> callbackUpdate(long id, String data) {
			return Map.of("update_id", id, "callback_query", Map.of(
					"id", "callback-" + id, "from", Map.of("id", 42), "data", data,
					"message", Map.of("message_id", 50, "chat", Map.of("id", 42, "type", "private"))));
		}

		private void sendMessage(HttpExchange exchange) throws IOException {
			var body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
			messages.add(body);
			initialMessage.countDown();
			if (body.contains("Молоко — 1.5 л")) savedMessage.countDown();
			respondSuccess(exchange);
		}

		private void respondSuccess(HttpExchange exchange) throws IOException {
			respond(exchange, Map.of("ok", true, "result", true));
		}

		private void respond(HttpExchange exchange, Map<String, Object> body) throws IOException {
			var bytes = mapper.writeValueAsBytes(body);
			exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
			exchange.sendResponseHeaders(200, bytes.length);
			try (var output = exchange.getResponseBody()) {
				output.write(bytes);
			}
		}
	}
}
