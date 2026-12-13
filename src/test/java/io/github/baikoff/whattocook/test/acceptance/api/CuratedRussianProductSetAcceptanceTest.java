package io.github.baikoff.whattocook.test.acceptance.api;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.baikoff.whattocook.WhatToCookApplication;
import java.io.IOException;
import java.math.BigDecimal;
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
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class CuratedRussianProductSetAcceptanceTest {
	private static final long DRY = 93_000_001;
	private static final long COOKED = 93_000_002;
	private static final long CHICKEN = 93_000_003;
	private static final long MILK = 93_000_004;
	private static final String RELEASE = "curated-fixture-source-v1";
	private static final String SET_VERSION = "ru-basic-fixture-v1";
	private static final String GRAINS = "Cereal Grains and Pasta";
	private static final String CUSTOM_CHICKEN = "Моя куриная грудка";
	private final ObjectMapper mapper = new ObjectMapper();
	@TempDir private Path directory;

	@Test
	@DisplayName("Русский набор отдельно от всей базы: поиск, состояния, происхождение, повторное применение и сохранность исходных данных")
	void curatedSetPreservesSourceAndNutritionAcrossRepeatedApplicationAndSourceRevision() throws Exception {
		// Все названия, FDC ID и показатели условные. Настоящие модели и рабочая БД не используются.
		var source = writeSource("source-v1", List.of(
				food(DRY, "Fixture rice, dry", GRAINS, "300", "7", "0.5", "75"),
				food(COOKED, "Fixture rice, cooked", GRAINS, "100", "3", "0.2", "23"),
				food(CHICKEN, "Fixture chicken breast, raw", "Poultry Products", "100", "20", "2", "0"),
				food(MILK, "Fixture milk, 2% fat", "Dairy and Egg Products", "50", "3", "2", "5"),
				food(93_000_005, "Fixture oat bran, raw", GRAINS, "200", "10", "4", "50"),
				food(93_000_006, "Fixture rice flour, dry", GRAINS, "250", "5", "1", "60")));
		var dictionary = writeDictionary();
		try (var database = new PostgreSQLContainer("postgres:18.6-alpine").withDatabaseName("curated_set_acceptance")) {
			database.start();
			Map<Long, JsonNode> original;
			List<Long> allIds;
			try (var app = start(database, source, RELEASE, true, dictionary, false)) {
				var all = get(app, "/api/products?size=100");
				assertThat(all.path("total").asInt()).isEqualTo(6);
				original = all.path("items").valueStream().collect(Collectors.toMap(
						item -> Long.parseLong(item.path("source").path("externalId").asString()), Function.identity()));
				allIds = ids(all);
				assertThat(original.get(DRY).path("nameRu").isNull()).isTrue();
			}

			try (var app = start(database, source, RELEASE, false, dictionary, true)) {
				var rice = search(app, "рис", "russian");
				assertThat(rice.path("total").asInt())
						.as("Русский набор должен находить две разные записи риса без вызова модели").isEqualTo(2);
				assertThat(ids(rice)).containsExactly(original.get(DRY).path("id").asLong(), original.get(COOKED).path("id").asLong());
				var dry = details(app, original.get(DRY));
				var cooked = details(app, original.get(COOKED));
				assertCurated(dry, "Рис белый, сухой", "Крупы и макаронные изделия", original.get(DRY));
				assertCurated(cooked, "Рис белый, приготовленный", "Крупы и макаронные изделия", original.get(COOKED));
				assertThat(dry.path("per100g").path("energyKcal").decimalValue()).isEqualByComparingTo("300");
				assertThat(cooked.path("per100g").path("energyKcal").decimalValue()).isEqualByComparingTo("100");
				assertThat(search(app, "рис сухой", "russian").path("total").asInt()).isOne();
				assertThat(search(app, "рис приготовленный", "russian").path("total").asInt()).isOne();
				assertThat(search(app, "курица", "russian").path("items").get(0).path("name").asString())
						.as("Русский синоним находит название «Куриная грудка»").isEqualTo("Куриная грудка, сырая");
				assertCurated(details(app, original.get(MILK)), "Молоко 2% жирности", "Молочные продукты и яйца", original.get(MILK));
				assertThat(search(app, "milk", "all").path("total").asInt()).as("Английский поиск сохраняется").isOne();
				assertThat(get(app, "/api/products?collection=russian&size=100").path("total").asInt()).isEqualTo(4);
				assertThat(search(app, "oat bran", "russian").path("total").asInt()).isZero();
				assertThat(search(app, "oat bran", "all").path("total").asInt()).isOne();
				assertThat(search(app, "rice", "all").path("total").asInt()).isEqualTo(3);
				assertAllUnchanged(app, original, allIds);

				// Подготовка пользовательского изменения: редактора продуктов пока нет.
				int changed = app.getBean(JdbcTemplate.class).update(
						"UPDATE nutrition_products SET name_ru = ? WHERE id = ?", CUSTOM_CHICKEN, original.get(CHICKEN).path("id").asLong());
				assertThat(changed).isOne();
			}

			// Тот же файл повторно: нет новых продуктов, пользовательское имя не затирается.
			try (var app = start(database, source, RELEASE, false, dictionary, true)) {
				assertAllUnchanged(app, original, allIds);
				assertThat(get(app, "/api/products?collection=russian&size=100").path("total").asInt()).isEqualTo(4);
				assertThat(details(app, original.get(CHICKEN)).path("name").asString()).isEqualTo(CUSTOM_CHICKEN);
				assertCurated(details(app, original.get(DRY)), "Рис белый, сухой", "Крупы и макаронные изделия", original.get(DRY));
			}

			// Сохранённый набор доступен без исходных файлов и без запущенной модели.
			var absentSource = directory.resolve("absent-source.json");
			var absentDictionary = directory.resolve("absent-dictionary.json");
			try (var app = start(database, absentSource, RELEASE, false, absentDictionary, false)) {
				assertThat(search(app, "рис", "russian").path("total").asInt()).isEqualTo(2);
				assertThat(details(app, original.get(CHICKEN)).path("name").asString()).isEqualTo(CUSTOM_CHICKEN);
				assertAllUnchanged(app, original, allIds);
			}

			// Обновившаяся исходная запись требует своего перевода, старое «сухой» недопустимо.
			var revised = writeSource("source-v2", List.of(food(DRY, "Fixture rice, cooked, revised", GRAINS, "120", "3", "0.3", "25")));
			try (var app = start(database, revised, "curated-fixture-source-v2", true, absentDictionary, false)) {
				var changed = details(app, original.get(DRY));
				assertThat(changed.path("nameRu").isNull()).isTrue();
				assertThat(changed.path("name").asString()).isEqualTo("Fixture rice, cooked, revised");
				assertThat(changed.has("translation")).isTrue();
				assertThat(changed.path("translation").isNull()).isTrue();
				assertThat(changed.path("per100g").path("energyKcal").decimalValue()).isEqualByComparingTo("120");
				assertThat(search(app, "рис сухой", "russian").path("total").asInt()).isZero();
				assertThat(search(app, "рис", "russian").path("total").asInt()).isOne();
				assertThat(get(app, "/api/products?collection=russian&size=100").path("total").asInt()).isEqualTo(3);
				assertThat(ids(get(app, "/api/products?size=100"))).containsExactlyElementsOf(allIds);
				assertThat(details(app, original.get(CHICKEN)).path("name").asString()).isEqualTo(CUSTOM_CHICKEN);
			}
		}
	}

	private void assertCurated(JsonNode item, String name, String category, JsonNode original) {
		assertThat(item.path("name").asString()).isEqualTo(name);
		assertThat(item.path("nameRu").asString()).isEqualTo(name);
		assertThat(item.path("category").asString()).isEqualTo(category);
		assertUnchanged(item, original);
		var translation = item.path("translation");
		assertThat(translation.path("method").asString()).as("Подготовленный набор не выдаётся за перевод локальной модели").isEqualTo("CURATED");
		assertThat(translation.path("catalogVersion").asString()).isEqualTo(SET_VERSION);
		assertThat(translation.has("model")).isTrue();
		assertThat(translation.path("model").isNull()).isTrue();
		assertThat(translation.has("reviewed")).isTrue();
		assertThat(translation.path("reviewed").asBoolean()).as("Без проверки пользователем не заявляем проверку человеком").isFalse();
	}
	private void assertAllUnchanged(ConfigurableApplicationContext app, Map<Long, JsonNode> original, List<Long> allIds) throws Exception {
		var all = get(app, "/api/products?collection=all&size=100");
		assertThat(all.path("total").asInt()).isEqualTo(original.size());
		assertThat(ids(all)).containsExactlyElementsOf(allIds);
		for (var item : all.path("items")) assertUnchanged(item, original.get(Long.parseLong(item.path("source").path("externalId").asString())));
	}
	private void assertUnchanged(JsonNode item, JsonNode original) {
		for (var field : List.of("id", "originalName", "originalCategory", "per100g", "source", "state", "stateConfirmed")) {
			assertThat(item.path(field)).as("Локализация не изменяет исходное поле %s", field).isEqualTo(original.path(field));
		}
		assertThat(item.path("stateConfirmed").asBoolean()).isFalse();
	}
	private List<Long> ids(JsonNode page) { return page.path("items").valueStream().map(item -> item.path("id").asLong()).toList(); }
	private JsonNode details(ConfigurableApplicationContext app, JsonNode original) throws Exception { return get(app, "/api/products/" + original.path("id").asLong()); }
	private JsonNode search(ConfigurableApplicationContext app, String query, String collection) throws Exception {
		return get(app, "/api/products?collection=" + collection + "&query=" + URLEncoder.encode(query, StandardCharsets.UTF_8));
	}
	private JsonNode get(ConfigurableApplicationContext app, String path) throws Exception {
		int port = ((WebServerApplicationContext) app).getWebServer().getPort();
		try (var http = HttpClient.newHttpClient()) {
			var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).timeout(Duration.ofSeconds(10)).GET().build();
			var response = http.send(request, HttpResponse.BodyHandlers.ofString());
			assertThat(response.statusCode()).as("HTTP справочника: %s", path).isEqualTo(200);
			return mapper.readTree(response.body());
		}
	}
	private ConfigurableApplicationContext start(PostgreSQLContainer database, Path source, String sourceVersion,
			boolean importEnabled, Path dictionary, boolean curatedEnabled) {
		var app = new SpringApplication(WhatToCookApplication.class);
		app.setRegisterShutdownHook(false);
		return app.run("--server.port=0", "--server.address=127.0.0.1", "--spring.datasource.url=" + database.getJdbcUrl(),
				"--spring.datasource.username=" + database.getUsername(), "--spring.datasource.password=" + database.getPassword(),
				"--spring.jpa.hibernate.ddl-auto=validate", "--app.images.directory=target/test-curated-set-images",
				"--app.telegram.enabled=false", "--app.food-assistant.enabled=false", "--app.nutrition.translation.enabled=false",
				"--app.nutrition.import.enabled=" + importEnabled, "--app.nutrition.import.location=" + source.toUri(),
				"--app.nutrition.import.format=USDA_SR_LEGACY_JSON", "--app.nutrition.import.version=" + sourceVersion,
				"--app.nutrition.curated-translation.enabled=" + curatedEnabled,
				"--app.nutrition.curated-translation.location=" + dictionary.toUri());
	}
	private Path writeDictionary() throws IOException {
		var path = directory.resolve("russian-set.json");
		Files.writeString(path, mapper.writeValueAsString(Map.of("schemaVersion", 1, "datasetVersion", SET_VERSION,
				"source", Map.of("code", "USDA_FDC", "dataset", "SR_LEGACY", "version", RELEASE), "products", List.of(
						entry(DRY, "Fixture rice, dry", GRAINS, "Рис белый, сухой", "Крупы и макаронные изделия", "рис"),
						entry(COOKED, "Fixture rice, cooked", GRAINS, "Рис белый, приготовленный", "Крупы и макаронные изделия", "рис"),
						entry(CHICKEN, "Fixture chicken breast, raw", "Poultry Products", "Куриная грудка, сырая", "Птица", "курица"),
						entry(MILK, "Fixture milk, 2% fat", "Dairy and Egg Products", "Молоко 2% жирности", "Молочные продукты и яйца", "молоко")))), StandardCharsets.UTF_8);
		return path;
	}
	private Map<String, Object> entry(long externalId, String originalName, String originalCategory,
			String nameRu, String categoryRu, String alias) {
		return Map.of("externalId", Long.toString(externalId), "originalName", originalName, "originalCategory", originalCategory,
				"nameRu", nameRu, "categoryRu", categoryRu, "aliases", List.of(alias));
	}
	private Path writeSource(String name, List<Map<String, Object>> foods) throws IOException {
		var path = directory.resolve(name + ".json");
		Files.writeString(path, mapper.writeValueAsString(Map.of("SRLegacyFoods", foods)), StandardCharsets.UTF_8);
		return path;
	}
	private Map<String, Object> food(long id, String name, String category, String energy, String protein, String fat, String carbs) {
		var nutrients = new ArrayList<Map<String, Object>>();
		int[] nutrientIds = {1008, 1003, 1004, 1005};
		var values = List.of(energy, protein, fat, carbs);
		for (int i = 0; i < nutrientIds.length; i++) nutrients.add(Map.of("nutrient",
				Map.of("id", nutrientIds[i], "unitName", i == 0 ? "kcal" : "g"), "amount", new BigDecimal(values.get(i))));
		return Map.of("fdcId", id, "dataType", "SR Legacy", "description", name, "publicationDate", "4/1/2019",
				"foodCategory", Map.of("description", category), "foodNutrients", nutrients);
	}
}
