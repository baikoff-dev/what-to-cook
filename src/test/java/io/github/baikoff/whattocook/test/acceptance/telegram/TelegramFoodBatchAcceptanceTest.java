package io.github.baikoff.whattocook.test.acceptance.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.baikoff.whattocook.WhatToCookApplication;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.ObjectMapper;

class TelegramFoodBatchAcceptanceTest {
	private static final String DISH = "Борщ для партии";
	private static final String OTHER_DISH = "Рис с яйцом для партии";
	private static final String DESCRIPTION = """
			Приготовил борщ: примерно 1.5 кг свинины, вроде корейка, варилась в кастрюле
			на 5 литров. Добавил капусту, её количество не знаю, и 2 столовые ложки
			томатной пасты. Небольшую свёклу обжарил без масла. Выход блюда не измерял.
			""";
	private static final String OTHER_DESCRIPTION = "Рис с яйцом: 200 г риса и 2 яйца. Выход не измерял.";

	@Test
	@DisplayName("Явное подтверждение сохраняет одну партию, доступную после перезапуска без повторного ИИ-разбора")
	void confirmedSnapshotIsSavedOnceAndSurvivesApplicationRestart() throws Exception {
		try (var database = new PostgreSQLContainer("postgres:18.6-alpine").withDatabaseName("food_batch_test");
				var api = new FakeApis()) {
			database.start();
			Map<String, Long> savedCounts;
			try (var application = startApplication(database, api)) {
				var before = recordCounts(application);
				var draft = describe(api, 42, DESCRIPTION, DISH);
				api.modelAvailable = false;
				api.click(42, draft, button(draft, "Проверить и сохранить"));
				var review = api.awaitMessage(42, message -> hasButton(message, "Подтвердить сохранение"));
				assertContents(review.text());
				button(review, "Уточнить состав");
				assertThat(recordCounts(application)).as("Показ проверки ещё не является согласием на сохранение").isEqualTo(before);
				assertThat(api.modelRequests).as("Показ проверки использует уже разобранный состав").hasValue(1);

				var confirmation = button(review, "Подтвердить сохранение");
				api.click(42, review, confirmation);
				api.awaitMessage(42, message -> normalized(message.text()).matches("(?s).*партия.*сохранена.*"));
				savedCounts = recordCounts(application);
				assertThat(savedCounts).as("Подтверждённая партия должна быть записана в PostgreSQL").isNotEqualTo(before);
				assertThat(savedCounts.get("recipes")).as("Сохранение партии не создаёт рецепт каталога").isEqualTo(before.get("recipes"));
				assertThat(savedCounts.get("cooking_records")).as("Партия не подменяет историю рецептов").isEqualTo(before.get("cooking_records"));

				api.click(42, review, confirmation);
				// /start — барьер: runner обрабатывает его после повторного нажатия.
				var menu = startMenu(api, 42);
				assertThat(recordCounts(application)).as("Повторное подтверждение не создаёт дубликат").isEqualTo(savedCounts);
				openSavedBatch(api, 42, menu);
				assertThat(api.modelRequests).as("Сохранение и просмотр не вызывают модель заново").hasValue(1);

				var otherMenu = startMenu(api, 43);
				api.click(43, otherMenu, button(otherMenu, "Мои партии"));
				var otherList = api.awaitMessage(43, message -> normalized(message.text()).contains("парт"));
				assertThat(otherList.text()).as("Другой пользователь не видит чужую партию").doesNotContain(DISH);
				assertThat(batchButtons(otherList, DISH)).isEmpty();
			}

			// Новый контекст создаёт новые сервисы и пустые временные сессии, база остаётся той же.
			try (var restarted = startApplication(database, api)) {
				openSavedBatch(api, 42, startMenu(api, 42));
				assertThat(recordCounts(restarted)).as("Просмотр после перезапуска не меняет сохранённые данные").isEqualTo(savedCounts);
				assertThat(api.modelRequests).as("После перезапуска читается сохранённый снимок, а не новый ответ ИИ").hasValue(1);
			}
		}
	}

	@Test
	@DisplayName("Старая кнопка подтверждения не сохраняет ни прежний, ни новый проверяемый черновик")
	void staleConfirmationCannotSaveAnotherReviewedDraft() throws Exception {
		try (var database = new PostgreSQLContainer("postgres:18.6-alpine").withDatabaseName("food_batch_stale_test");
				var api = new FakeApis()) {
			database.start();
			try (var application = startApplication(database, api)) {
				var before = recordCounts(application);
				var first = describe(api, 42, DESCRIPTION, DISH);
				api.click(42, first, button(first, "Проверить и сохранить"));
				var firstReview = api.awaitMessage(42, message -> hasButton(message, "Подтвердить сохранение"));
				var oldConfirmation = button(firstReview, "Подтвердить сохранение");

				// describe начинает новый диалог через /start: старое согласие больше не действует.
				var second = describe(api, 42, OTHER_DESCRIPTION, OTHER_DISH);
				api.click(42, second, button(second, "Проверить и сохранить"));
				var secondReview = api.awaitMessage(42, message -> hasButton(message, "Подтвердить сохранение"));
				assertThat(secondReview.text()).contains(OTHER_DISH).doesNotContain(DISH);
				api.modelAvailable = false;

				api.click(42, firstReview, oldConfirmation);
				var menu = startMenu(api, 42);
				assertThat(recordCounts(application)).as("Устаревшее подтверждение не должно сохранять текущую или старую партию").isEqualTo(before);
				api.click(42, menu, button(menu, "Мои партии"));
				var list = api.awaitMessage(42, message -> normalized(message.text()).contains("парт"));
				assertThat(list.text()).doesNotContain(DISH, OTHER_DISH);
				assertThat(api.modelRequests).hasValue(2);
			}
		}
	}

	private ConfigurableApplicationContext startApplication(PostgreSQLContainer database, FakeApis api) {
		var application = new SpringApplication(WhatToCookApplication.class);
		application.setRegisterShutdownHook(false);
		return application.run(
				"--server.port=0", "--server.address=127.0.0.1",
				"--spring.datasource.url=" + database.getJdbcUrl(),
				"--spring.datasource.username=" + database.getUsername(),
				"--spring.datasource.password=" + database.getPassword(),
				"--spring.jpa.hibernate.ddl-auto=validate",
				"--app.images.directory=target/test-food-batch-images",
				"--app.telegram.enabled=true", "--app.telegram.token=batch-test-token",
				"--app.telegram.allowed-user-ids=42,43", "--app.telegram.api-base-url=" + api.baseUrl(),
				"--app.food-assistant.enabled=true", "--app.food-assistant.base-url=" + api.baseUrl(),
				"--app.food-assistant.model=qwen3.5:9b-q4_K_M");
	}

	private Outgoing describe(FakeApis api, long userId, String description, String dish) throws InterruptedException {
		var menu = startMenu(api, userId);
		api.click(userId, menu, button(menu, "Описать приготовленное"));
		api.awaitMessage(userId, message -> normalized(message.text()).contains("опиши"));
		api.enqueueText(userId, description);
		return api.awaitMessage(userId, message -> message.text().contains(dish)
				&& normalized(message.text()).contains("черновик состава"));
	}

	private Outgoing startMenu(FakeApis api, long userId) throws InterruptedException {
		api.enqueueText(userId, "/start");
		return api.awaitMessage(userId, message -> message.text().contains("Что приготовить?"));
	}

	private void openSavedBatch(FakeApis api, long userId, Outgoing menu) throws InterruptedException {
		api.click(userId, menu, button(menu, "Мои партии"));
		var list = api.awaitMessage(userId, message -> normalized(message.text()).contains("парт"));
		var entries = batchButtons(list, DISH);
		assertThat(entries).as("В списке должна быть ровно одна сохранённая партия борща").hasSize(1);
		api.click(userId, list, entries.getFirst());
		var details = api.awaitMessage(userId, message -> message.text().contains(DISH)
				&& normalized(message.text()).contains("свинин"));
		assertContents(details.text());
		assertThat(normalized(details.text())).as("Сохранённая партия не должна представляться несохранённым черновиком")
				.doesNotContain("ничего не сохранено");
	}

	private void assertContents(String text) {
		var normalized = normalized(text);
		assertThat(text).contains(DISH);
		assertThat(normalized).contains("свинин", "корейк", "капуст", "томатная паста", "2 столовые ложки", "свекл", "без масла")
				.containsPattern("примерно 1[.,]5\\s*кг");
		assertThat(normalized.lines().filter(line -> line.contains("капуст")).toList())
				.anySatisfy(line -> assertThat(line).containsPattern("неизвест|не указан"));
		assertThat(normalized.lines().filter(line -> line.contains("выход готового")).toList())
				.anySatisfy(line -> assertThat(line).containsPattern("неизвест|не указан"));
		assertThat(normalized).doesNotContainPattern("\\d[\\d.,]*\\s*ккал");
	}

	private List<Button> batchButtons(Outgoing message, String dish) {
		return message.buttons().stream().filter(item -> item.text().contains(dish)).toList();
	}

	private Button button(Outgoing message, String label) {
		var result = message.buttons().stream().filter(item -> item.text().equals(label)).findFirst();
		assertThat(result).as("В сообщении должно быть действие «%s». Получено: %s", label, message.buttons()).isPresent();
		return result.orElseThrow();
	}

	private static boolean hasButton(Outgoing message, String label) {
		return message.buttons().stream().anyMatch(item -> item.text().equals(label));
	}

	private Map<String, Long> recordCounts(ConfigurableApplicationContext application) {
		var jdbc = application.getBean(JdbcTemplate.class);
		var counts = new LinkedHashMap<String, Long>();
		for (var table : jdbc.queryForList("SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename", String.class)) {
			counts.put(table, jdbc.queryForObject("SELECT COUNT(*) FROM public.\"" + table.replace("\"", "\"\"") + "\"", Long.class));
		}
		return counts;
	}

	private static String normalized(String text) { return text.toLowerCase(Locale.ROOT).replace('ё', 'е'); }
	private record Button(String text, String callbackData) {}
	private record Outgoing(long chatId, long messageId, String text, List<Button> buttons) {}

	private static final class FakeApis implements AutoCloseable {
		private static final String DRAFT = """
				{"dish":"Борщ для партии","ingredients":[
				 {"name":"Свинина","reported_quantity":"примерно 1.5 кг","uncertainties":["Вроде корейка"]},
				 {"name":"Капуста","reported_quantity":null,"uncertainties":["Количество неизвестно"]},
				 {"name":"Томатная паста","reported_quantity":"2 столовые ложки","uncertainties":[]},
				 {"name":"Свёкла","reported_quantity":"небольшая свёкла","uncertainties":[]}],
				 "cookware_capacity_l":5,"finished_yield_l":null,
				 "process_facts":["Свинина варилась", "Свёкла обжарена без масла"]}
				""";
		private static final String OTHER_DRAFT = """
				{"dish":"Рис с яйцом для партии","ingredients":[
				 {"name":"Рис","reported_quantity":"200 г","uncertainties":[]},
				 {"name":"Яйцо","reported_quantity":"2 шт.","uncertainties":[]}],
				 "cookware_capacity_l":null,"finished_yield_l":null,"process_facts":[]}
				""";
		private final ObjectMapper mapper = new ObjectMapper();
		private final BlockingQueue<Map<String, Object>> updates = new LinkedBlockingQueue<>();
		private final BlockingQueue<Outgoing> outgoing = new LinkedBlockingQueue<>();
		private final List<Outgoing> history = new CopyOnWriteArrayList<>();
		private final AtomicInteger updateIds = new AtomicInteger(10000);
		private final AtomicInteger messageIds = new AtomicInteger(100);
		private final AtomicInteger modelRequests = new AtomicInteger();
		private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
		private final HttpServer server;
		private volatile boolean modelAvailable = true;

		private FakeApis() throws IOException {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.setExecutor(executor);
			server.createContext("/botbatch-test-token/getUpdates", this::getUpdates);
			server.createContext("/botbatch-test-token/sendMessage", this::sendMessage);
			server.createContext("/botbatch-test-token/answerCallbackQuery", this::success);
			server.createContext("/api/chat", this::chat);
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
			updates.add(Map.of("update_id", id, "callback_query", Map.of("id", "batch-" + id,
					"from", Map.of("id", userId), "data", button.callbackData(), "message", Map.of(
							"message_id", message.messageId(), "chat", Map.of("id", userId, "type", "private")))));
		}

		private Outgoing awaitMessage(long chatId, Predicate<Outgoing> matches) throws InterruptedException {
			long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
			while (System.nanoTime() < deadline) {
				var message = outgoing.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
				if (message != null && message.chatId() == chatId && matches.test(message)) return message;
			}
			throw new AssertionError("Бот не прислал ожидаемое сообщение в чат " + chatId + ". Ответы: " + history);
		}

		private void getUpdates(HttpExchange exchange) throws IOException {
			exchange.getRequestBody().readAllBytes();
			try {
				var update = updates.poll(50, TimeUnit.MILLISECONDS);
				respond(exchange, Map.of("ok", true, "result", update == null ? List.of() : List.of(update)));
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				exchange.close();
			}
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

		private void chat(HttpExchange exchange) throws IOException {
			var request = mapper.readTree(exchange.getRequestBody().readAllBytes());
			modelRequests.incrementAndGet();
			if (!modelAvailable) {
				exchange.sendResponseHeaders(503, -1);
				exchange.close();
				return;
			}
			boolean other = request.path("messages").valueStream().anyMatch(message ->
					"user".equals(message.path("role").asString()) && message.path("content").asString().contains(OTHER_DESCRIPTION));
			respond(exchange, Map.of("done", true, "done_reason", "stop", "message", Map.of(
					"role", "assistant", "content", other ? OTHER_DRAFT : DRAFT)));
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

		@Override
		public void close() {
			server.stop(0);
			executor.shutdownNow();
		}
	}
}
