package io.github.baikoff.whattocook.test.acceptance.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.baikoff.whattocook.telegram.polling.TelegramLongPollingRunner;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;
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
import java.util.function.Predicate;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TelegramFoodClarificationAcceptanceTest extends AbstractIntegrationTest {
	private static final String DESCRIPTION = """
			Готовил борщ: примерно 1.5 кг свинины, вроде корейка, поставил вариться
			в кастрюлю на 5 литров. Добавил капусту, её количество не знаю, и соус.
			Небольшую свёклу отдельно обжарил. Выход готового блюда не измерял.
			""";
	private static final String CLARIFICATION = """
			Соус — томатная паста, 2 столовые ложки. Сколько капусты было — не знаю.
			Свёклу обжаривал без масла. Остальное без изменений.
			""";
	private static final FakeApis API = new FakeApis();

	@Autowired
	private TelegramLongPollingRunner pollingRunner;
	@Autowired
	private JdbcTemplate jdbcTemplate;

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("app.telegram.enabled", () -> true);
		registry.add("app.telegram.token", () -> "clarification-test-token");
		registry.add("app.telegram.allowed-user-ids", () -> "42");
		registry.add("app.telegram.api-base-url", API::baseUrl);
		registry.add("app.food-assistant.enabled", () -> true);
		registry.add("app.food-assistant.base-url", API::baseUrl);
		registry.add("app.food-assistant.model", () -> "qwen3.5:9b-q4_K_M");
	}

	@AfterAll
	void cleanup() {
		pollingRunner.stop();
		API.close();
	}

	@Test
	@DisplayName("Уточнение обновляет текущий состав, сохраняет прежние данные и не выдумывает неизвестное")
	void clarificationUpdatesCurrentDraftWithoutSavingOrGuessingUnknownAmounts() throws InterruptedException {
		var recordsBefore = recordCounts();
		API.enqueueText(9101, "/start");
		var menu = API.awaitMessage(message -> message.text().contains("Что приготовить?"));
		API.enqueueCallback(9102, button(menu, "Описать приготовленное").callbackData());
		API.awaitMessage(message -> normalized(message.text()).contains("опиши"));
		API.enqueueText(9103, DESCRIPTION);
		var initial = API.awaitMessage(message -> normalized(message.text()).contains("черновик состава"));
		assertThat(normalized(initial.text())).contains("свинин", "капуст", "свекл", "соус");

		var clarify = button(initial, "Уточнить состав");
		API.enqueueCallback(9104, clarify.callbackData());
		var question = API.awaitMessage(message -> {
			var text = normalized(message.text());
			return text.contains("соус") && text.contains("капуст") && text.contains("свекл") && text.contains("масл");
		});
		assertThat(normalized(question.text())).as("Неизвестное количество разрешено не угадывать")
				.contains("не знаю");

		API.enqueueText(9105, CLARIFICATION);
		var updated = API.awaitMessage(message -> {
			var text = normalized(message.text());
			return text.contains("черновик") && text.contains("томатная паста");
		});
		var text = normalized(updated.text());
		assertThat(text).contains("свинин", "свекл", "2 столовые ложки", "без масла", "ничего не сохранено");
		assertThat(text).as("Уточнение соуса не должно стереть прежнее количество мяса")
				.containsPattern("примерно 1[.,]5\\s*кг");
		assertThat(text.lines().filter(line -> line.contains("капуст")).toList())
				.anySatisfy(line -> assertThat(line).containsPattern("неизвест|не указан"));
		assertThat(text.lines().filter(line -> line.contains("выход готового")).toList())
				.anySatisfy(line -> assertThat(line).containsPattern("неизвест|не указан"));
		assertThat(text).doesNotContainPattern("\\d[\\d.,]*\\s*ккал");
		assertThat(API.modelRequests).as("Модель должна получить исходное описание вместе с уточнением")
				.anySatisfy(request -> {
					var userText = String.join("\n", request.path("messages").valueStream()
							.filter(message -> "user".equals(message.path("role").asString()))
							.map(message -> message.path("content").asString()).toList());
					assertThat(userText).contains(DESCRIPTION, CLARIFICATION);
				});
		assertThat(recordCounts()).as("Уточнение черновика не записывает рецепты, историю или партию в базу")
				.isEqualTo(recordsBefore);
	}

	private Button button(Outgoing message, String label) {
		var result = message.buttons().stream().filter(item -> item.text().equals(label)).findFirst();
		assertThat(result).as("В сообщении должно быть действие «%s». Получено: %s", label, message.buttons()).isPresent();
		return result.orElseThrow();
	}

	private Map<String, Long> recordCounts() {
		var counts = new LinkedHashMap<String, Long>();
		for (var table : jdbcTemplate.queryForList(
				"SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename", String.class)) {
			counts.put(table, jdbcTemplate.queryForObject(
					"SELECT COUNT(*) FROM public.\"" + table.replace("\"", "\"\"") + "\"", Long.class));
		}
		return counts;
	}

	private static String normalized(String text) {
		return text.toLowerCase(Locale.ROOT).replace('ё', 'е');
	}

	private record Button(String text, String callbackData) {}
	private record Outgoing(String text, List<Button> buttons) {}

	private static final class FakeApis implements AutoCloseable {
		private static final String INITIAL_DRAFT = """
				{"dish":"Борщ","ingredients":[
				 {"name":"Свинина","reported_quantity":"примерно 1.5 кг","uncertainties":["Вроде корейка"]},
				 {"name":"Соус","reported_quantity":null,"uncertainties":["Неизвестны название и количество"]},
				 {"name":"Капуста","reported_quantity":null,"uncertainties":["Количество неизвестно"]},
				 {"name":"Свёкла","reported_quantity":"небольшая свёкла","uncertainties":[]}],
				 "cookware_capacity_l":5,"finished_yield_l":null,
				 "process_facts":["Свинина варилась", "Свёкла обжарена, масло не уточнено"]}
				""";
		private static final String UPDATED_DRAFT = """
				{"dish":"Борщ","ingredients":[
				 {"name":"Свинина","reported_quantity":"примерно 1.5 кг","uncertainties":["Вроде корейка"]},
				 {"name":"Томатная паста","reported_quantity":"2 столовые ложки","uncertainties":[]},
				 {"name":"Капуста","reported_quantity":null,"uncertainties":["Количество по-прежнему неизвестно"]},
				 {"name":"Свёкла","reported_quantity":"небольшая свёкла","uncertainties":[]}],
				 "cookware_capacity_l":5,"finished_yield_l":null,
				 "process_facts":["Свинина варилась", "Свёкла обжарена без масла"]}
				""";
		private final ObjectMapper mapper = new ObjectMapper();
		private final BlockingQueue<Map<String, Object>> updates = new LinkedBlockingQueue<>();
		private final BlockingQueue<Outgoing> outgoing = new LinkedBlockingQueue<>();
		private final List<Outgoing> history = new CopyOnWriteArrayList<>();
		private final List<JsonNode> modelRequests = new CopyOnWriteArrayList<>();
		private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
		private final HttpServer server;

		private FakeApis() {
			try {
				server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
				server.setExecutor(executor);
				server.createContext("/botclarification-test-token/getUpdates", this::getUpdates);
				server.createContext("/botclarification-test-token/sendMessage", this::sendMessage);
				server.createContext("/botclarification-test-token/answerCallbackQuery", this::success);
				server.createContext("/api/chat", this::chat);
				server.start();
			} catch (IOException exception) {
				executor.shutdownNow();
				throw new IllegalStateException("Не удалось запустить подменные API для уточнения еды", exception);
			}
		}

		private String baseUrl() { return "http://127.0.0.1:" + server.getAddress().getPort(); }

		private void enqueueText(long updateId, String text) {
			updates.add(Map.of("update_id", updateId, "message", Map.of("message_id", updateId,
					"from", Map.of("id", 42), "chat", Map.of("id", 42, "type", "private"), "text", text)));
		}

		private void enqueueCallback(long updateId, String data) {
			updates.add(Map.of("update_id", updateId, "callback_query", Map.of(
					"id", "clarification-" + updateId, "from", Map.of("id", 42), "data", data,
					"message", Map.of("message_id", 50, "chat", Map.of("id", 42, "type", "private")))));
		}

		private Outgoing awaitMessage(Predicate<Outgoing> matches) throws InterruptedException {
			long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
			while (System.nanoTime() < deadline) {
				var message = outgoing.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
				if (message != null && matches.test(message)) return message;
			}
			throw new AssertionError("Бот не прислал ожидаемое сообщение. Ответы: " + history);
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
			assertThat(request.path("chat_id").asLong()).isEqualTo(42);
			var buttons = new ArrayList<Button>();
			request.path("reply_markup").path("inline_keyboard").valueStream().flatMap(row -> row.valueStream())
					.forEach(button -> buttons.add(new Button(button.path("text").asString(), button.path("callback_data").asString())));
			var message = new Outgoing(request.path("text").asString(), List.copyOf(buttons));
			history.add(message);
			outgoing.add(message);
			respond(exchange, Map.of("ok", true, "result", Map.of("message_id", 50)));
		}

		private void chat(HttpExchange exchange) throws IOException {
			var request = mapper.readTree(exchange.getRequestBody().readAllBytes());
			modelRequests.add(request);
			boolean clarified = request.path("messages").valueStream()
					.anyMatch(message -> "user".equals(message.path("role").asString())
							&& message.path("content").asString().contains(CLARIFICATION));
			respond(exchange, Map.of("done", true, "done_reason", "stop", "message", Map.of(
					"role", "assistant", "content", clarified ? UPDATED_DRAFT : INITIAL_DRAFT)));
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
