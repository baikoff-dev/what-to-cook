package io.github.baikoff.whattocook.test.acceptance.api;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import io.github.baikoff.whattocook.WhatToCookApplication;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class ProductRussianLocalizationAcceptanceTest {
	private static final String RICE = "Rice, white, long-grain, dry";
	private static final String CHICKEN = "Chicken breast, meat only, skinless, raw";
	private static final String BEETS = "Beets, raw";
	private static final String MODEL = "translation-test-model";
	private final ObjectMapper mapper = new ObjectMapper();
	@TempDir private Path directory;

	@Test
	@DisplayName("Русские названия, категории и синонимы сохраняются отдельно от исходных данных, обработка продолжается после перезапуска")
	void russianSearchSurvivesRestartWithoutChangingNutritionAndDoesNotUseStaleTranslation() throws Exception {
		// Условные продукты и КБЖУ; HTTP-стенд имитирует локальную модель, настоящая Ollama не вызывается.
		var source = writeSource("v1", List.of(
				food(92000001, RICE, "Cereal Grains and Pasta", "300", "7", "0.5", "75"),
				food(92000002, CHICKEN, "Poultry Products", "100", "20", "2", "0"),
				food(92000003, BEETS, "Vegetables and Vegetable Products", "40", "1", "0", "9")));
		try (var database = new PostgreSQLContainer("postgres:18.6-alpine").withDatabaseName("product_russian_acceptance");
				var model = new FakeOllama()) {
			database.start();
			JsonNode originalRice;
			List<Long> originalIds;
			try (var app = start(database, source, "test-source-v1", true, false, model)) {
				var initial = get(app, "/api/products");
				assertThat(initial.path("total").asInt()).isEqualTo(3);
				originalIds = initial.path("items").valueStream().map(item -> item.path("id").asLong()).toList();
				originalRice = search(app, "rice").path("items").get(0);
				assertThat(originalRice.path("name").asString()).isEqualTo(RICE);
				assertThat(model.requests).hasValue(0);
			}

			// Первый ограниченный запуск переводит только первые два продукта.
			try (var app = start(database, source, "test-source-v1", false, true, model)) {
				var found = search(app, "рис");
				assertThat(found.path("total").asInt()).as("Русский запрос «рис» должен находить переведённый продукт").isOne();
				var rice = get(app, "/api/products/" + found.path("items").get(0).path("id").asLong());
				assertRice(rice, originalRice);
				assertThat(search(app, "rice").path("total").asInt()).as("Оригинальный английский поиск сохраняется").isOne();
				var chicken = search(app, "курица");
				assertThat(chicken.path("total").asInt()).as("Синоним «курица» находит название «Куриная грудка»").isOne();
				assertThat(chicken.path("items").get(0).path("name").asString()).isEqualTo("Куриная грудка без кожи, сырая");
				assertThat(search(app, "beets").path("items").get(0).path("name").asString()).isEqualTo(BEETS);
				assertThat(model.requests).hasValue(1);
				assertThat(model.seenProductIds).containsExactlyElementsOf(originalIds.subList(0, 2));
			}

			// Повторный запуск продолжает с третьей записи, не переводя первые две заново.
			try (var app = start(database, source, "test-source-v1", false, true, model)) {
				assertRice(search(app, "РИС").path("items").get(0), originalRice);
				assertThat(search(app, "свекла").path("items").get(0).path("name").asString()).isEqualTo("Свёкла сырая");
				assertThat(search(app, "свёкла").path("total").asInt()).isOne();
				assertThat(model.requests).hasValue(2);
				assertThat(model.seenProductIds).containsExactlyElementsOf(originalIds);
				assertThat(model.violations).isEmpty();
			}

			model.close();
			// Для просмотра больше не нужны ни модель, ни исходный файл.
			var missingSource = directory.resolve("absent.json");
			try (var app = start(database, missingSource, "test-source-v1", false, false, model)) {
				assertRice(search(app, "рис").path("items").get(0), originalRice);
				assertThat(search(app, "курица").path("total").asInt()).isOne();
				assertThat(model.requests).hasValue(2);
			}

			// Новая исходная версия меняет состояние и показатели риса.
			// Старый перевод «сухой» не должен приклеиться к новой записи «варёный».
			var changedSource = writeSource("v2", List.of(
					food(92000001, "Rice, white, long-grain, cooked", "Cereal Grains and Pasta", "130", "3", "0.2", "28")));
			try (var app = start(database, changedSource, "test-source-v2", true, false, model)) {
				var changed = get(app, "/api/products/" + originalRice.path("id").asLong());
				assertThat(changed.path("originalName").asString()).isEqualTo("Rice, white, long-grain, cooked");
				assertThat(changed.path("nameRu").isNull()).as("Новая исходная версия требует своего перевода").isTrue();
				assertThat(changed.path("name").asString()).isEqualTo(changed.path("originalName").asString());
				assertThat(changed.has("translation")).isTrue();
				assertThat(changed.path("translation").isNull()).isTrue();
				assertThat(changed.path("per100g").path("energyKcal").decimalValue()).isEqualByComparingTo("130");
				assertThat(search(app, "свекла").path("items").get(0).path("name").asString()).isEqualTo("Свёкла сырая");
				assertThat(model.requests).hasValue(2);
			}
		}
	}

	private void assertRice(JsonNode translated, JsonNode original) {
		assertThat(translated.path("id")).isEqualTo(original.path("id"));
		assertThat(translated.path("name").asString()).isEqualTo("Рис белый длиннозёрный, сухой");
		assertThat(translated.path("nameRu").asString()).isEqualTo("Рис белый длиннозёрный, сухой");
		assertThat(translated.path("originalName").asString()).isEqualTo(RICE);
		assertThat(translated.path("category").asString()).isEqualTo("Крупы и макаронные изделия");
		assertThat(translated.path("originalCategory").asString()).isEqualTo("Cereal Grains and Pasta");
		assertThat(translated.path("per100g")).as("Перевод не меняет ни один показатель пищевой ценности").isEqualTo(original.path("per100g"));
		assertThat(translated.path("source")).as("Источник, внешний ID и версия остаются прежними").isEqualTo(original.path("source"));
		assertThat(translated.path("stateConfirmed").asBoolean()).as("Перевод не подтверждает соответствие ингредиенту").isFalse();
		assertThat(translated.path("translation").path("method").asString()).isEqualTo("MACHINE");
		assertThat(translated.path("translation").path("model").asString()).isEqualTo(MODEL);
		assertThat(translated.path("translation").path("reviewed").asBoolean()).isFalse();
	}

	private ConfigurableApplicationContext start(PostgreSQLContainer database, Path source, String version,
			boolean importEnabled, boolean translationEnabled, FakeOllama model) {
		var app = new SpringApplication(WhatToCookApplication.class);
		app.setRegisterShutdownHook(false);
		return app.run("--server.port=0", "--server.address=127.0.0.1",
				"--spring.datasource.url=" + database.getJdbcUrl(), "--spring.datasource.username=" + database.getUsername(),
				"--spring.datasource.password=" + database.getPassword(), "--spring.jpa.hibernate.ddl-auto=validate",
				"--app.images.directory=target/test-russian-product-images", "--app.telegram.enabled=false", "--app.food-assistant.enabled=false",
				"--app.nutrition.catalog-location=classpath:nutrition/products-v1.json", "--app.nutrition.import.enabled=" + importEnabled,
				"--app.nutrition.import.format=USDA_SR_LEGACY_JSON", "--app.nutrition.import.version=" + version,
				"--app.nutrition.import.location=" + source.toUri(), "--app.nutrition.translation.enabled=" + translationEnabled,
				"--app.nutrition.translation.base-url=" + model.baseUrl(), "--app.nutrition.translation.model=" + MODEL,
				"--app.nutrition.translation.batch-size=2", "--app.nutrition.translation.max-products=2",
				"--app.nutrition.translation.request-timeout=5s");
	}

	private JsonNode search(ConfigurableApplicationContext app, String query) throws Exception {
		return get(app, "/api/products?query=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
	}
	private JsonNode get(ConfigurableApplicationContext app, String path) throws Exception {
		int port = ((WebServerApplicationContext) app).getWebServer().getPort();
		var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10)).GET().build();
		try (var client = HttpClient.newHttpClient()) {
			var response = client.send(request, HttpResponse.BodyHandlers.ofString());
			assertThat(response.statusCode()).as("Ожидается рабочий API продуктов: %s", path).isEqualTo(200);
			return mapper.readTree(response.body());
		}
	}
	private Path writeSource(String name, List<Map<String, Object>> products) throws IOException {
		var path = directory.resolve(name + ".json");
		Files.writeString(path, mapper.writeValueAsString(Map.of("SRLegacyFoods", products)), StandardCharsets.UTF_8);
		return path;
	}
	private Map<String, Object> food(long id, String name, String category, String energy, String protein, String fat, String carbs) {
		return Map.of("fdcId", id, "dataType", "SR Legacy", "description", name, "publicationDate", "4/1/2019",
				"foodCategory", Map.of("description", category), "foodNutrients", List.of(
						nutrient(1008, "kcal", energy), nutrient(1003, "g", protein), nutrient(1004, "g", fat), nutrient(1005, "g", carbs)));
	}
	private Map<String, Object> nutrient(int id, String unit, String amount) {
		return Map.of("nutrient", Map.of("id", id, "unitName", unit), "amount", new BigDecimal(amount));
	}

	private static final class FakeOllama implements AutoCloseable {
		private final ObjectMapper mapper = new ObjectMapper();
		private final AtomicInteger requests = new AtomicInteger();
		private final List<Long> seenProductIds = new CopyOnWriteArrayList<>();
		private final List<String> violations = new CopyOnWriteArrayList<>();
		private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
		private final HttpServer server;
		private final String url;
		private boolean closed;
		FakeOllama() throws IOException {
			server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
			server.setExecutor(executor);
			server.createContext("/api/chat", this::translate);
			server.start();
			url = "http://127.0.0.1:" + server.getAddress().getPort();
		}
		String baseUrl() { return url; }
		private void translate(HttpExchange exchange) throws IOException {
			requests.incrementAndGet();
			try {
				var body = mapper.readTree(exchange.getRequestBody().readAllBytes());
				if (!MODEL.equals(body.path("model").asString()) || body.path("stream").asBoolean()) {
					violations.add("Ожидается выбранная тестовая модель без потокового ответа");
				}
				var messages = body.path("messages");
				var input = mapper.readTree(messages.get(messages.size() - 1).path("content").asString()).path("products");
				if (!input.isArray() || input.isEmpty() || input.size() > 2) throw new IllegalArgumentException("Ожидается JSON products, до двух записей");
				var translated = new ArrayList<Map<String, Object>>();
				for (var item : input) {
					long id = item.path("id").asLong();
					seenProductIds.add(id);
					if (id <= 0 || item.has("per100g")) violations.add("Перевод получает ID и описания, не показатели КБЖУ");
					var name = item.path("originalName").asString();
					var nameRu = switch (name) {
						case RICE -> "Рис белый длиннозёрный, сухой";
						case CHICKEN -> "Куриная грудка без кожи, сырая";
						case BEETS -> "Свёкла сырая";
						default -> throw new IllegalArgumentException("Неожиданный продукт");
					};
					var categoryRu = switch (item.path("originalCategory").asString()) {
						case "Cereal Grains and Pasta" -> "Крупы и макаронные изделия";
						case "Poultry Products" -> "Птица";
						case "Vegetables and Vegetable Products" -> "Овощи";
						default -> throw new IllegalArgumentException("Неожиданная категория");
					};
					translated.add(Map.of("id", id, "nameRu", nameRu, "categoryRu", categoryRu,
							"aliases", name.equals(CHICKEN) ? List.of("курица") : name.equals(BEETS) ? List.of("свекла") : List.of("рис")));
				}
				respond(exchange, 200, Map.of("done", true, "done_reason", "stop", "model", MODEL,
						"message", Map.of("role", "assistant", "content", mapper.writeValueAsString(Map.of("products", translated)))));
			} catch (RuntimeException exception) {
				violations.add(exception.getMessage() == null ? "Неверный запрос перевода" : exception.getMessage());
				respond(exchange, 400, Map.of("error", "Некорректный тестовый запрос перевода"));
			}
		}
		private void respond(HttpExchange exchange, int status, Map<String, Object> response) throws IOException {
			var bytes = mapper.writeValueAsBytes(response);
			exchange.getResponseHeaders().set("Content-Type", "application/json; charset=UTF-8");
			exchange.sendResponseHeaders(status, bytes.length);
			try (var output = exchange.getResponseBody()) { output.write(bytes); }
			finally { exchange.close(); }
		}
		@Override public void close() {
			if (!closed) { closed = true; server.stop(0); executor.shutdownNow(); }
		}
	}
}
