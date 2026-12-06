package io.github.baikoff.whattocook.test.acceptance.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.baikoff.whattocook.telegram.polling.TelegramLongPollingRunner;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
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
import tools.jackson.databind.ObjectMapper;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TelegramFoodDraftAcceptanceTest extends AbstractIntegrationTest {

	private static final String DESCRIPTION = """
			Вчера приготовил борщ. Примерно 1.5 кг свинины, вроде была корейка,
			порезал и поставил вариться в кастрюлю примерно на 5 литров.
			Добавил 6 картофелин, суммарно примерно 1 кг.
			Небольшую луковицу и морковь обжарил без масла, добавил соус
			и отправил всё в кастрюлю. Капусту добавил замороженную,
			сколько её было — не знаю. Небольшую свёклу натёр и обжарил,
			добавил 2 столовые ложки уксуса и соль.
			Дождался мягкости картофеля и капусты.
			""";
	private static final FakeApis API = new FakeApis();

	@Autowired
	private TelegramLongPollingRunner pollingRunner;

	@Autowired
	private JdbcTemplate jdbcTemplate;

	@DynamicPropertySource
	static void properties(DynamicPropertyRegistry registry) {
		registry.add("app.telegram.enabled", () -> true);
		registry.add("app.telegram.token", () -> "test-token");
		registry.add("app.telegram.allowed-user-ids", () -> "42,43");
		registry.add("app.telegram.api-base-url", API::baseUrl);
		registry.add("app.food-assistant.enabled", () -> true);
		registry.add("app.food-assistant.base-url", API::baseUrl);
		registry.add("app.food-assistant.model", () -> "qwen3.5:9b-q4_K_M");
	}

	@AfterAll
	void cleanup() {
		API.releaseModel.countDown();
		pollingRunner.stop();
		API.close();
	}

	@Test
	@DisplayName("Описание еды превращается в черновик без записи в базу и блокировки остальных чатов")
	void descriptionBecomesDraftWithoutBlockingOtherChatsOrSavingRecords() throws InterruptedException {
		var recordsBefore = recordCounts();
		API.enqueueText(8101, 42, "/start");
		var menu = API.awaitMessage(42, message -> message.text().contains("Что приготовить?"));
		var entry = menu.buttons().stream()
				.filter(button -> button.text().equals("Описать приготовленное"))
				.findFirst();
		assertThat(entry)
				.as("В стартовом меню должно быть действие «Описать приготовленное»")
				.isPresent();

		API.enqueueCallback(8102, 42, entry.orElseThrow().callbackData());
		API.awaitMessage(42, message -> {
			var text = normalized(message.text());
			return text.contains("приготов") && (text.contains("опиши") || text.contains("напиши"));
		});
		API.enqueueText(8103, 42, DESCRIPTION);
		API.awaitMessage(42, message -> normalized(message.text()).contains("разбираю"));
		assertThat(API.modelRequested.await(5, TimeUnit.SECONDS))
				.as("Описание должно попасть в подменный Ollama API, а не в настоящую модель")
				.isTrue();

		try {
			API.enqueueText(8104, 43, "/start");
			API.awaitMessage(43, message -> message.text().contains("Что приготовить?"));
			assertThat(API.releaseModel.getCount())
					.as("Другой чат должен получить ответ до завершения разбора еды")
					.isEqualTo(1);
		} finally {
			API.releaseModel.countDown();
		}

		var draft = API.awaitMessage(42, message -> normalized(message.text()).contains("черновик"));
		var text = normalized(draft.text());
		assertThat(text).contains("свинин", "картоф", "лук", "морков", "соус", "капуст", "свекл", "уксус", "соль");
		assertThat(text).containsPattern("1[.,]5\\s*кг").contains("1 кг", "2 столовые ложки");
		assertThat(text.lines().filter(line -> line.contains("капуст")).toList())
				.as("Неизвестное количество капусты должно быть явно обозначено")
				.anySatisfy(line -> assertThat(line).containsPattern("неизвест|не указан|уточн"));
		assertThat(text.lines().filter(line -> line.contains("выход") || line.contains("объем готового")).toList())
				.as("Ёмкость кастрюли нельзя подставлять вместо неизвестного выхода готового блюда")
				.anySatisfy(line -> assertThat(line).containsPattern("неизвест|не указан|уточн"));
		assertThat(text).doesNotContainPattern("\\d[\\d.,]*\\s*ккал");
		assertThat(API.modelRequests).anySatisfy(body -> {
			var request = API.mapper.readTree(body);
			assertThat(request.path("model").asString()).isEqualTo("qwen3.5:9b-q4_K_M");
			assertThat(request.path("messages").valueStream()
					.filter(message -> message.path("role").asString().equals("user"))
					.map(message -> message.path("content").asString()).toList())
					.contains(DESCRIPTION);
		});
		assertThat(API.history).noneMatch(message -> message.chatId() == 43 && normalized(message.text()).contains("черновик"));
		assertThat(recordCounts()).as("Черновик не должен создавать записи в базе").isEqualTo(recordsBefore);
	}

	private Map<String, Long> recordCounts() {
		var counts = new LinkedHashMap<String, Long>();
		var tables = jdbcTemplate.queryForList(
				"SELECT tablename FROM pg_tables WHERE schemaname = 'public' ORDER BY tablename", String.class);
		for (var table : tables) {
			var quotedTable = "public.\"" + table.replace("\"", "\"\"") + "\"";
			counts.put(table, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM " + quotedTable, Long.class));
		}
		return counts;
	}

	private static String normalized(String text) {
		return text.toLowerCase(Locale.ROOT).replace('ё', 'е');
	}

	private record Button(String text, String callbackData) {
	}

	private record Outgoing(long chatId, String text, List<Button> buttons) {
	}

	private static final class FakeApis implements AutoCloseable {
		private static final String MODEL_DRAFT = """
				{
				  "dish":"Борщ",
				  "ingredients":[
				    {"name":"Свинина","reported_quantity":"примерно 1.5 кг","uncertainties":["Пользователь не уверен, что это корейка"]},
				    {"name":"Картофель","reported_quantity":"6 шт., суммарно примерно 1 кг","uncertainties":[]},
				    {"name":"Лук","reported_quantity":"небольшая луковица","uncertainties":[]},
				    {"name":"Морковь","reported_quantity":null,"uncertainties":["Количество не указано"]},
				    {"name":"Соус","reported_quantity":null,"uncertainties":["Неизвестны название и количество"]},
				    {"name":"Капуста","reported_quantity":null,"uncertainties":["Пользователь не знает количество"]},
				    {"name":"Свёкла","reported_quantity":"небольшая свёкла","uncertainties":[]},
				    {"name":"Уксус","reported_quantity":"2 столовые ложки","uncertainties":[]},
				    {"name":"Соль","reported_quantity":null,"uncertainties":["Количество не указано"]}
				  ],
				  "cookware_capacity_l":5,
				  "finished_yield_l":null,
				  "process_facts":["Свинина варилась", "Лук и морковь обжарены без масла", "Свёкла обжарена, масло не уточнено"],
				  "questions":[],
				  "calculation_status":"нужны уточнения"
				}
				""";

		private final ObjectMapper mapper = new ObjectMapper();
		private final BlockingQueue<Map<String, Object>> updates = new LinkedBlockingQueue<>();
		private final BlockingQueue<Outgoing> outgoing = new LinkedBlockingQueue<>();
		private final List<Outgoing> history = new CopyOnWriteArrayList<>();
		private final List<String> modelRequests = new CopyOnWriteArrayList<>();
		private final CountDownLatch modelRequested = new CountDownLatch(1);
		private final CountDownLatch releaseModel = new CountDownLatch(1);
		private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
		private final HttpServer server;

		private FakeApis() {
			try {
				server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
				server.setExecutor(executor);
				server.createContext("/bottest-token/getUpdates", this::getUpdates);
				server.createContext("/bottest-token/sendMessage", this::sendMessage);
				server.createContext("/bottest-token/answerCallbackQuery", this::success);
				server.createContext("/api/chat", this::chat);
				server.start();
			} catch (IOException exception) {
				executor.shutdownNow();
				throw new IllegalStateException("Не удалось запустить подменные Telegram и Ollama API", exception);
			}
		}

		private String baseUrl() {
			return "http://127.0.0.1:" + server.getAddress().getPort();
		}

		private void enqueueText(long updateId, long userId, String text) {
			updates.add(Map.of("update_id", updateId, "message", Map.of(
					"message_id", updateId, "from", Map.of("id", userId),
					"chat", Map.of("id", userId, "type", "private"), "text", text)));
		}

		private void enqueueCallback(long updateId, long userId, String data) {
			updates.add(Map.of("update_id", updateId, "callback_query", Map.of(
					"id", "food-callback-" + updateId, "from", Map.of("id", userId), "data", data,
					"message", Map.of("message_id", 50, "chat", Map.of("id", userId, "type", "private")))));
		}

		private Outgoing awaitMessage(long chatId, Predicate<Outgoing> matches) throws InterruptedException {
			long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
			while (System.nanoTime() < deadline) {
				var message = outgoing.poll(Math.max(1, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
				if (message != null && message.chatId() == chatId && matches.test(message)) {
					return message;
				}
			}
			throw new AssertionError("Бот не прислал ожидаемое сообщение в чат " + chatId + ". Ответы: " + history);
		}

		private void getUpdates(HttpExchange exchange) throws IOException {
			exchange.getRequestBody().readAllBytes();
			var update = updates.poll();
			respond(exchange, Map.of("ok", true, "result", update == null ? List.of() : List.of(update)));
		}

		private void sendMessage(HttpExchange exchange) throws IOException {
			var request = mapper.readTree(exchange.getRequestBody().readAllBytes());
			var buttons = new ArrayList<Button>();
			request.path("reply_markup").path("inline_keyboard").valueStream()
					.flatMap(row -> row.valueStream())
					.forEach(button -> buttons.add(new Button(
							button.path("text").asString(), button.path("callback_data").asString())));
			var message = new Outgoing(request.path("chat_id").asLong(), request.path("text").asString(), List.copyOf(buttons));
			history.add(message);
			outgoing.add(message);
			respond(exchange, Map.of("ok", true, "result", Map.of("message_id", 50)));
		}

		private void chat(HttpExchange exchange) throws IOException {
			modelRequests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
			modelRequested.countDown();
			try {
				if (!releaseModel.await(20, TimeUnit.SECONDS)) {
					exchange.sendResponseHeaders(504, -1);
					exchange.close();
					return;
				}
			} catch (InterruptedException exception) {
				Thread.currentThread().interrupt();
				exchange.close();
				return;
			}
			respond(exchange, Map.of("model", "qwen3.5:9b-q4_K_M", "done", true,
					"message", Map.of("role", "assistant", "content", MODEL_DRAFT)));
		}

		private void success(HttpExchange exchange) throws IOException {
			exchange.getRequestBody().readAllBytes();
			respond(exchange, Map.of("ok", true, "result", true));
		}

		private void respond(HttpExchange exchange, Map<String, Object> response) throws IOException {
			var bytes = mapper.writeValueAsBytes(response);
			exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
			exchange.sendResponseHeaders(200, bytes.length);
			try (var output = exchange.getResponseBody()) {
				output.write(bytes);
			} finally {
				exchange.close();
			}
		}

		@Override
		public void close() {
			releaseModel.countDown();
			server.stop(0);
			executor.shutdownNow();
		}
	}
}
