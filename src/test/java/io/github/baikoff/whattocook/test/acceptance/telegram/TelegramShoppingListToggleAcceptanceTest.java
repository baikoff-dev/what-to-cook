package io.github.baikoff.whattocook.test.acceptance.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;
import io.github.baikoff.whattocook.shopping.repository.ShoppingListItemRepository;
import io.github.baikoff.whattocook.shopping.service.ShoppingListService;
import io.github.baikoff.whattocook.telegram.polling.TelegramLongPollingRunner;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TelegramShoppingListToggleAcceptanceTest extends AbstractIntegrationTest {

	private static final FakeTelegramApi TELEGRAM_API = new FakeTelegramApi();

	@Autowired
	private TelegramLongPollingRunner pollingRunner;

	@Autowired
	private ShoppingListItemRepository shoppingListItemRepository;

	@Autowired
	private ShoppingListService shoppingListService;

	private long itemId;

	@DynamicPropertySource
	static void telegramProperties(DynamicPropertyRegistry registry) {
		registry.add("app.telegram.enabled", () -> true);
		registry.add("app.telegram.token", () -> "test-token");
		registry.add("app.telegram.allowed-user-ids", () -> "42");
		registry.add("app.telegram.api-base-url", TELEGRAM_API::baseUrl);
	}

	@BeforeEach
	void prepareShoppingList() {
		shoppingListItemRepository.deleteAllInBatch();
		var form = validRecipeForm();
		form.getIngredients().getFirst().setName("Тестовая крупа");
		form.getIngredients().getFirst().setAmount(new BigDecimal("500"));
		form.getIngredients().getFirst().setUnit(MeasurementUnit.GRAM);
		var recipeId = recipeManagementService.create(form);
		itemId = shoppingListService.addRecipe(recipeId, 2).getFirst().id();
	}

	@AfterAll
	void stopTelegramApi() {
		pollingRunner.stop();
		TELEGRAM_API.stop();
	}

	@Test
	@DisplayName("Кнопка отмечает покупку и обновляет сообщение после удаления позиции")
	void productButtonUpdatesMessageEvenIfItemHasBeenRemoved() throws InterruptedException {
		TELEGRAM_API.releaseUpdates(itemId);

		assertThat(TELEGRAM_API.awaitInitialMessage(Duration.ofSeconds(5)))
				.as("Бот должен показать список покупок")
				.isTrue();
		assertThat(TELEGRAM_API.initialMessageBody())
				.contains("☐ Тестовая крупа — 500 г")
				.contains("\"callback_data\":\"SHOPPING_TOGGLE:" + itemId + "\"");

		assertThat(TELEGRAM_API.awaitCallbackAnswer(Duration.ofSeconds(5)))
				.as("Бот должен подтвердить нажатие Telegram-кнопки")
				.isTrue();
		assertThat(TELEGRAM_API.awaitEditedMessage(Duration.ofSeconds(5)))
				.as("Бот должен обновить исходное сообщение, а не прислать новое")
				.isTrue();

		assertThat(TELEGRAM_API.callbackAnswerBody())
				.contains("\"callback_query_id\":\"shopping-callback-55\"");
		assertThat(TELEGRAM_API.editedMessageBody())
				.contains("\"chat_id\":42")
				.contains("\"message_id\":38")
				.contains("Осталось 0 из 1")
				.contains("✅ Тестовая крупа — 500 г")
				.contains("\"callback_data\":\"SHOPPING_TOGGLE:" + itemId + "\"");
		assertThat(shoppingListService.getList().getFirst().purchased()).isTrue();

		shoppingListService.deleteItem(itemId);
		TELEGRAM_API.releaseStaleCallback();
		assertThat(TELEGRAM_API.awaitMenuMessage(Duration.ofSeconds(5)))
				.as("После кнопки удалённой позиции бот должен ответить на следующую команду /start")
				.isTrue();
		assertThat(TELEGRAM_API.menuMessageBody()).contains("Что приготовить?");
		assertThat(TELEGRAM_API.awaitRefreshedMessage(Duration.ofSeconds(5)))
				.as("Кнопка удалённой позиции должна обновить устаревший список в чате")
				.isTrue();
		assertThat(TELEGRAM_API.editedMessageBody())
				.contains("\"message_id\":38", "Список покупок пока пуст")
				.doesNotContain("SHOPPING_TOGGLE:" + itemId);
	}

	private static final class FakeTelegramApi {

		private static final byte[] EMPTY_UPDATES =
				"{\"ok\":true,\"result\":[]}".getBytes(StandardCharsets.UTF_8);
		private static final byte[] SUCCESS =
				"{\"ok\":true,\"result\":true}".getBytes(StandardCharsets.UTF_8);

		private final HttpServer server;
		private final AtomicBoolean updatesReleased = new AtomicBoolean();
		private final AtomicBoolean commandServed = new AtomicBoolean();
		private final AtomicBoolean initialMessageSent = new AtomicBoolean();
		private final AtomicBoolean callbackServed = new AtomicBoolean();
		private final AtomicBoolean staleCallbackReleased = new AtomicBoolean();
		private final AtomicBoolean staleCallbackServed = new AtomicBoolean();
		private final CountDownLatch initialMessage = new CountDownLatch(1);
		private final CountDownLatch callbackAnswered = new CountDownLatch(1);
		private final CountDownLatch editedMessage = new CountDownLatch(1);
		private final CountDownLatch refreshedMessage = new CountDownLatch(1);
		private final CountDownLatch menuMessage = new CountDownLatch(1);
		private volatile long itemId;
		private volatile String initialMessageBody;
		private volatile String callbackAnswerBody;
		private volatile String editedMessageBody;
		private volatile String menuMessageBody;

		private FakeTelegramApi() {
			try {
				server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
				server.createContext("/bottest-token/getUpdates", this::handleGetUpdates);
				server.createContext("/bottest-token/sendMessage", this::handleSendMessage);
				server.createContext("/bottest-token/answerCallbackQuery", this::handleCallbackAnswer);
				server.createContext("/bottest-token/editMessageText", this::handleEditMessage);
				server.start();
			} catch (IOException exception) {
				throw new IllegalStateException("Не удалось запустить поддельный Telegram API", exception);
			}
		}

		private String baseUrl() {
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}

		private void releaseUpdates(long shoppingListItemId) {
			itemId = shoppingListItemId;
			updatesReleased.set(true);
		}

		private boolean awaitInitialMessage(Duration timeout) throws InterruptedException {
			return initialMessage.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}

		private boolean awaitCallbackAnswer(Duration timeout) throws InterruptedException {
			return callbackAnswered.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}

		private boolean awaitEditedMessage(Duration timeout) throws InterruptedException {
			return editedMessage.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}

		private void releaseStaleCallback() {
			staleCallbackReleased.set(true);
		}

		private boolean awaitRefreshedMessage(Duration timeout) throws InterruptedException {
			return refreshedMessage.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}

		private boolean awaitMenuMessage(Duration timeout) throws InterruptedException {
			return menuMessage.await(timeout.toMillis(), TimeUnit.MILLISECONDS);
		}

		private String menuMessageBody() {
			return menuMessageBody;
		}

		private String initialMessageBody() {
			return initialMessageBody;
		}

		private String callbackAnswerBody() {
			return callbackAnswerBody;
		}

		private String editedMessageBody() {
			return editedMessageBody;
		}

		private void stop() {
			server.stop(0);
		}

		private void handleGetUpdates(HttpExchange exchange) throws IOException {
			byte[] response;
			if (updatesReleased.get() && commandServed.compareAndSet(false, true)) {
				response = shoppingCommand();
			} else if (initialMessageSent.get() && callbackServed.compareAndSet(false, true)) {
				response = shoppingCallback(4302, "shopping-callback-55");
			} else if (staleCallbackReleased.get() && staleCallbackServed.compareAndSet(false, true)) {
				response = staleCallbackAndNextCommand();
			} else {
				response = EMPTY_UPDATES;
			}
			respond(exchange, response);
		}

		private byte[] shoppingCommand() {
			return ("""
					{"ok":true,"result":[{
					  "update_id":4301,
					  "message":{
					    "message_id":37,
					    "from":{"id":42,"is_bot":false,"first_name":"Артём"},
					    "chat":{"id":42,"type":"private","first_name":"Артём"},
					    "date":1794916800,
					    "text":"/shopping"
					  }
					}]}
					""").getBytes(StandardCharsets.UTF_8);
		}

		private byte[] shoppingCallback(long updateId, String callbackId) {
			return ("""
					{"ok":true,"result":[{
					  "update_id":%d,
					  "callback_query":{
					    "id":"%s",
					    "from":{"id":42,"is_bot":false,"first_name":"Артём"},
					    "message":{
					      "message_id":38,
					      "chat":{"id":42,"type":"private","first_name":"Артём"},
					      "date":1794916801,
					      "text":"Список покупок"
					    },
					    "data":"SHOPPING_TOGGLE:%d"
					  }
					}]}
					""".formatted(updateId, callbackId, itemId)).getBytes(StandardCharsets.UTF_8);
		}

		private byte[] staleCallbackAndNextCommand() {
			var callback = new String(shoppingCallback(4303, "shopping-callback-56"), StandardCharsets.UTF_8);
			var nextCommand = """
					,{
					  "update_id":4304,
					  "message":{
					    "message_id":39,
					    "from":{"id":42,"is_bot":false,"first_name":"Артём"},
					    "chat":{"id":42,"type":"private","first_name":"Артём"},
					    "date":1794916802,
					    "text":"/start"
					  }
					}]}
					""";
			return (callback.substring(0, callback.lastIndexOf(']')) + nextCommand)
					.getBytes(StandardCharsets.UTF_8);
		}

		private void handleSendMessage(HttpExchange exchange) throws IOException {
			var body = readRequestBody(exchange);
			if (staleCallbackServed.get()) {
				menuMessageBody = body;
				menuMessage.countDown();
			} else {
				initialMessageBody = body;
				initialMessageSent.set(true);
				initialMessage.countDown();
			}
			respond(exchange, SUCCESS);
		}

		private void handleCallbackAnswer(HttpExchange exchange) throws IOException {
			callbackAnswerBody = readRequestBody(exchange);
			callbackAnswered.countDown();
			respond(exchange, SUCCESS);
		}

		private void handleEditMessage(HttpExchange exchange) throws IOException {
			editedMessageBody = readRequestBody(exchange);
			if (staleCallbackServed.get()) {
				refreshedMessage.countDown();
			} else {
				editedMessage.countDown();
			}
			respond(exchange, SUCCESS);
		}

		private String readRequestBody(HttpExchange exchange) throws IOException {
			return new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
		}

		private void respond(HttpExchange exchange, byte[] body) throws IOException {
			exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
			exchange.sendResponseHeaders(200, body.length);
			try (var responseBody = exchange.getResponseBody()) {
				responseBody.write(body);
			}
		}
	}
}
