package io.github.baikoff.whattocook.test.acceptance.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.baikoff.whattocook.WhatToCookApplication;
import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.food.service.model.FoodBatchDetails;
import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import io.github.baikoff.whattocook.food.service.model.FoodDraftInput;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

class TelegramBatchNutritionAcceptanceTest {
	private static final String DISH = "Рис с курицей для расчёта";
	private static final String RICE = "Тестовый рис сухой";
	private static final String CHICKEN = "Тестовое куриное филе сырое";
	private static final String OIL = "Тестовое растительное масло";

	@Test
	@DisplayName("КБЖУ партии считается по подтверждённым массам, неизвестное не становится нулём, а сохранённый результат воспроизводим")
	void partialCalculationBecomesCompleteAndSurvivesCatalogUpdateWithoutChangingBatch() throws Exception {
		try (var database = new PostgreSQLContainer("postgres:18.6-alpine").withDatabaseName("batch_nutrition_test");
				var api = new FakeTelegram()) {
			database.start();
			FoodBatchDetails original;
			try (var application = startApplication(database, api, "v1")) {
				original = prepareBatch(application);
				var batch = openBatch(api);
				var calculate = button(batch, "Рассчитать КБЖУ");
				api.click(42, batch, calculate);

				selectProductAndMass(api, "рис", RICE, "100 г");
				selectProductAndMass(api, "курин", CHICKEN, "примерно 200 г");
				selectProductAndMass(api, "масло", OIL, "не знаю");
				var partial = api.awaitMessage(42, message -> isCalculation(message) && normalized(message.text()).contains("частич"));
				assertPartial(partial.text());
				api.click(42, partial, button(partial, "Сохранить расчёт"));
				var savedPartial = api.awaitMessage(42, message -> hasButton(message, "Посмотреть расчёт"));
				api.click(42, savedPartial, button(savedPartial, "Посмотреть расчёт"));
				var partialDetails = api.awaitMessage(42, TelegramBatchNutritionAcceptanceTest::isCalculation);
				assertPartial(partialDetails.text());

				var correctOil = partialDetails.buttons().stream()
						.filter(item -> normalized(item.text()).contains("масло")).findFirst();
				assertThat(correctOil).as("Неизвестную массу масла должно быть можно уточнить, не вводя остальные ингредиенты заново").isPresent();
				api.click(42, partialDetails, correctOil.orElseThrow());
				awaitMassPrompt(api);
				api.enqueueText(42, "10 г");
				var complete = api.awaitMessage(42, message -> isCalculation(message) && normalized(message.text()).contains("полный"));
				assertComplete(complete.text());
				api.click(42, complete, button(complete, "Сохранить расчёт"));
				var savedComplete = api.awaitMessage(42, message -> hasButton(message, "Посмотреть расчёт"));
				api.click(42, savedComplete, button(savedComplete, "Посмотреть расчёт"));
				assertComplete(api.awaitMessage(42, TelegramBatchNutritionAcceptanceTest::isCalculation).text());
				assertBatchUnchanged(application, original);
				assertThat(api.modelRequests).as("Арифметика и выбор продуктов не требуют ИИ").hasValue(0);
			}

			// Новая версия справочника намеренно содержит другие значения риса.
			// Сохранённый расчёт обязан использовать собственный снимок прежних значений и источников.
			try (var restarted = startApplication(database, api, "v2")) {
				var batch = openBatch(api);
				var view = button(batch, "Посмотреть расчёт");
				api.click(42, batch, view);
				var restored = api.awaitMessage(42, TelegramBatchNutritionAcceptanceTest::isCalculation);
				assertComplete(restored.text());
				assertThat(restored.text()).contains("Тестовый справочник v1").doesNotContain("Тестовый справочник v2");
				// Проверяем, что новый справочник действительно загружен, а не случайно остался прежним.
				api.click(42, batch, button(batch, "Рассчитать КБЖУ"));
				awaitProductPrompt(api, "рис");
				api.enqueueText(42, RICE);
				var candidates = api.awaitMessage(42, message -> message.buttons().stream().anyMatch(item -> item.text().contains(RICE)));
				api.click(42, candidates, candidates.buttons().stream().filter(item -> item.text().contains(RICE)).findFirst().orElseThrow());
				var newProduct = awaitMassPrompt(api);
				assertThat(newProduct.text()).contains("Тестовый справочник v2");
				assertNutrientLine(newProduct.text(), "калорийность|калории|энергия", "250", "ккал");
				// Незавершённый новый расчёт не должен заменить сохранённый результат.
				batch = openBatch(api);
				view = button(batch, "Посмотреть расчёт");
				api.click(42, batch, view);
				assertComplete(api.awaitMessage(42, TelegramBatchNutritionAcceptanceTest::isCalculation).text());
				assertBatchUnchanged(restarted, original);

				// Даже известная кнопка чужого расчёта не должна раскрывать его другому владельцу.
				api.click(43, batch, view);
				startMenu(api, 43);
				assertThat(api.history.stream().filter(message -> message.chatId() == 43).toList())
						.noneSatisfy(message -> assertThat(message.text()).contains(DISH));
				assertThat(api.modelRequests).hasValue(0);
			}
		}
	}

	private FoodBatchDetails prepareBatch(ConfigurableApplicationContext application) {
		var draft = new FoodDraft(DISH, List.of(
				new FoodDraft.Ingredient("Рис", "100 г", List.of("Сухой")),
				new FoodDraft.Ingredient("Куриное филе", "примерно 200 г", List.of("Сырое")),
				new FoodDraft.Ingredient("Растительное масло", null, List.of("Количество неизвестно"))),
				new BigDecimal("5"), null, List.of("Рис с курицей приготовлены с маслом"));
		var source = FoodDraftInput.initial("100 г сухого риса, примерно 200 г сырого куриного филе, масло неизвестного количества. "
				+ "Посуда на 5 литров. Массу готового блюда не измерял.");
		return application.getBean(FoodBatchService.class).save(42, 42, UUID.randomUUID(), draft, source);
	}

	private ConfigurableApplicationContext startApplication(PostgreSQLContainer database, FakeTelegram api, String version) {
		var application = new SpringApplication(WhatToCookApplication.class);
		application.setRegisterShutdownHook(false);
		return application.run("--server.port=0", "--server.address=127.0.0.1",
				"--spring.datasource.url=" + database.getJdbcUrl(),
				"--spring.datasource.username=" + database.getUsername(),
				"--spring.datasource.password=" + database.getPassword(),
				"--spring.jpa.hibernate.ddl-auto=validate", "--app.images.directory=target/test-nutrition-images",
				"--app.telegram.enabled=true", "--app.telegram.token=nutrition-test-token",
				"--app.telegram.allowed-user-ids=42,43", "--app.telegram.api-base-url=" + api.baseUrl(),
				"--app.food-assistant.enabled=true", "--app.food-assistant.base-url=" + api.baseUrl(),
				"--app.nutrition.catalog-location=classpath:nutrition/calculation-products-" + version + ".json");
	}

	private Outgoing openBatch(FakeTelegram api) throws InterruptedException {
		var menu = startMenu(api, 42);
		api.click(42, menu, button(menu, "Мои партии"));
		var list = api.awaitMessage(42, message -> message.buttons().stream().anyMatch(item -> item.text().contains(DISH)));
		var entry = list.buttons().stream().filter(item -> item.text().contains(DISH)).findFirst().orElseThrow();
		api.click(42, list, entry);
		return api.awaitMessage(42, message -> message.text().contains(DISH) && normalized(message.text()).contains("куриное филе"));
	}

	private Outgoing startMenu(FakeTelegram api, long userId) throws InterruptedException {
		api.enqueueText(userId, "/start");
		return api.awaitMessage(userId, message -> message.text().contains("Что приготовить?"));
	}

	private void selectProductAndMass(FakeTelegram api, String ingredient, String product, String mass) throws InterruptedException {
		awaitProductPrompt(api, ingredient);
		api.enqueueText(42, product);
		var candidates = api.awaitMessage(42, message -> message.buttons().stream().anyMatch(item -> item.text().contains(product)));
		var candidate = candidates.buttons().stream().filter(item -> item.text().contains(product)).findFirst().orElseThrow();
		api.click(42, candidates, candidate);
		awaitMassPrompt(api);
		api.enqueueText(42, mass);
	}

	private void awaitProductPrompt(FakeTelegram api, String ingredient) throws InterruptedException {
		api.awaitMessage(42, message -> {
			var text = normalized(message.text());
			return text.contains(ingredient) && (text.contains("продукт") || text.contains("справочник"));
		});
	}

	private Outgoing awaitMassPrompt(FakeTelegram api) throws InterruptedException {
		return api.awaitMessage(42, message -> {
			var text = normalized(message.text());
			return text.contains("массу") || text.contains("масса") || text.contains("граммах");
		});
	}

	private void assertPartial(String text) {
		var normalized = normalized(text);
		assertThat(text).contains(DISH, "Тестовый справочник v1");
		assertThat(normalized).contains("частич", "приблиз", "растительное масло").containsPattern("не учтен|неучтен|неизвест");
		// Условные тестовые значения, НЕ справочные КБЖУ настоящих продуктов.
		// Рис: 300/10/1/60 на 100 г; курица: 100/20/2/0 на 100 г.
		// 100 г риса + 200 г курицы = 500 ккал, Б50, Ж5, У60, масло НЕ учтено.
		assertTotals(text, "500", "50", "5", "60");
	}

	private void assertComplete(String text) {
		assertThat(text).contains(DISH, "Тестовый справочник v1");
		assertThat(normalized(text)).contains("полный", "приблиз");
		// Ещё 10 г условного масла (900/0/100/0 на 100 г): +90 ккал и +10 г жира.
		assertTotals(text, "590", "50", "15", "60");
	}

	private void assertTotals(String text, String kcal, String protein, String fat, String carbs) {
		assertNutrientLine(text, "калорийность|калории|энергия", kcal, "ккал");
		assertNutrientLine(text, "белки", protein, "г");
		assertNutrientLine(text, "жиры", fat, "г");
		assertNutrientLine(text, "углеводы", carbs, "г");
		assertThat(normalized(text)).as("Без массы готового блюда нельзя выдавать числовой результат на 100 г готового блюда")
				.doesNotContainPattern("100\\s*г\\s*готового\\s*блюда\\s*[:—-]\\s*\\d");
	}

	private void assertNutrientLine(String text, String labels, String value, String unit) {
		assertThat(normalized(text).lines().toList()).as("Результат должен содержать %s: %s %s", labels, value, unit)
				.anySatisfy(line -> assertThat(line).containsPattern("(?:" + labels + ")[^\\d\\n]*" + value + "(?:[.,]0+)?\\s*" + unit + "(?=\\s|$|[.,;])"));
	}

	private void assertBatchUnchanged(ConfigurableApplicationContext application, FoodBatchDetails original) {
		var current = application.getBean(FoodBatchService.class).findById(42, original.id()).orElseThrow();
		assertThat(current.draft()).isEqualTo(original.draft());
		assertThat(current.source()).isEqualTo(original.source());
		assertThat(current.savedAt()).isEqualTo(original.savedAt());
	}

	private Button button(Outgoing message, String label) {
		var found = message.buttons().stream().filter(item -> item.text().equals(label)).findFirst();
		assertThat(found).as("В сообщении должно быть действие «%s». Получено: %s", label, message.buttons()).isPresent();
		return found.orElseThrow();
	}

	private static boolean hasButton(Outgoing message, String label) {
		return message.buttons().stream().anyMatch(item -> item.text().equals(label));
	}

	private static boolean isCalculation(Outgoing message) {
		var text = normalized(message.text());
		return text.contains("кбжу") && text.contains(normalized(DISH)) && !text.contains("кбжу пока не рассчитывается");
	}

	private static String normalized(String text) { return text.toLowerCase(Locale.ROOT).replace('ё', 'е'); }
	private record Button(String text, String callbackData) {}
	private record Outgoing(long chatId, long messageId, String text, List<Button> buttons) {}

	private static final class FakeTelegram implements AutoCloseable {
		private final ObjectMapper mapper = new ObjectMapper();
		private final BlockingQueue<Map<String, Object>> updates = new LinkedBlockingQueue<>();
		private final BlockingQueue<Outgoing> outgoing = new LinkedBlockingQueue<>();
		private final List<Outgoing> history = new CopyOnWriteArrayList<>();
		private final AtomicInteger updateIds = new AtomicInteger(20000);
		private final AtomicInteger messageIds = new AtomicInteger(100);
		private final AtomicInteger modelRequests = new AtomicInteger();
		private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
		private final HttpServer server;

		private FakeTelegram() throws IOException {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.setExecutor(executor);
			server.createContext("/botnutrition-test-token/getUpdates", this::getUpdates);
			server.createContext("/botnutrition-test-token/sendMessage", this::sendMessage);
			server.createContext("/botnutrition-test-token/answerCallbackQuery", this::success);
			server.createContext("/api/chat", exchange -> {
				exchange.getRequestBody().readAllBytes();
				modelRequests.incrementAndGet();
				exchange.sendResponseHeaders(503, -1);
				exchange.close();
			});
			server.start();
		}

		private String baseUrl() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

		private void enqueueText(long userId, String text) {
			long id = updateIds.incrementAndGet();
			updates.add(Map.of("update_id", id, "message", Map.of("message_id", id,
					"from", Map.of("id", userId), "chat", Map.of("id", userId, "type", "private"), "text", text)));
		}

		private void click(long userId, Outgoing message, Button button) {
			long id = updateIds.incrementAndGet();
			updates.add(Map.of("update_id", id, "callback_query", Map.of("id", "nutrition-" + id,
					"from", Map.of("id", userId), "data", button.callbackData(), "message", Map.of(
							"message_id", message.messageId(), "chat", Map.of("id", userId, "type", "private")))));
		}

		private Outgoing awaitMessage(long userId, Predicate<Outgoing> matches) throws InterruptedException {
			long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
			while (System.nanoTime() < deadline) {
				var message = outgoing.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
				if (message != null && message.chatId() == userId && matches.test(message)) return message;
			}
			throw new AssertionError("Бот не прислал ожидаемое сообщение в чат " + userId + ". Ответы: " + history);
		}

		private void getUpdates(HttpExchange exchange) throws IOException {
			exchange.getRequestBody().readAllBytes();
			try {
				var update = updates.poll(50, TimeUnit.MILLISECONDS);
				respond(exchange, Map.of("ok", true, "result", update == null ? List.of() : List.of(update)));
			} catch (InterruptedException exception) { Thread.currentThread().interrupt(); exchange.close(); }
		}

		private void sendMessage(HttpExchange exchange) throws IOException {
			var request = mapper.readTree(exchange.getRequestBody().readAllBytes());
			var buttons = new ArrayList<Button>();
			request.path("reply_markup").path("inline_keyboard").valueStream().flatMap(row -> row.valueStream())
					.forEach(item -> buttons.add(new Button(item.path("text").asString(), item.path("callback_data").asString())));
			var message = new Outgoing(request.path("chat_id").asLong(), messageIds.incrementAndGet(),
					request.path("text").asString(), List.copyOf(buttons));
			history.add(message);
			outgoing.add(message);
			respond(exchange, Map.of("ok", true, "result", Map.of("message_id", message.messageId())));
		}

		private void success(HttpExchange exchange) throws IOException {
			exchange.getRequestBody().readAllBytes();
			respond(exchange, Map.of("ok", true, "result", true));
		}

		private void respond(HttpExchange exchange, Map<String, Object> response) throws IOException {
			var bytes = mapper.writeValueAsBytes(response);
			exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
			exchange.sendResponseHeaders(200, bytes.length);
			try (var output = exchange.getResponseBody()) { output.write(bytes); }
			finally { exchange.close(); }
		}

		@Override public void close() { server.stop(0); executor.shutdownNow(); }
	}
}
