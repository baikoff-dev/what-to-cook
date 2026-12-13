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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

class ProductCatalogRestAcceptanceTest {
	private static final int PRODUCT_COUNT = 1105;
	private static final int PAGE_SIZE = 100;
	private static final long FIRST_EXTERNAL_ID = 90_000_000;
	private static final String RELEASE = "acceptance-fixture-v1";
	private static final String QUERY = "acceptance fixture";
	private final ObjectMapper mapper = new ObjectMapper();
	@TempDir private Path temporaryDirectory;

	@Test
	@DisplayName("Большой справочник импортируется в постоянную базу, доступен через API постранично и не дублируется при повторной загрузке")
	void importedCatalogIsSearchablePersistentAndIdempotent() throws Exception {
		// Условные данные в реальном формате выгрузки USDA SR Legacy, НЕ значения настоящих продуктов.
		// Больше 1000 записей: новый справочник не должен наследовать ограничение маленького JSON-каталога.
		var source = writeUsdaFixture();
		try (var database = new PostgreSQLContainer("postgres:18.6-alpine").withDatabaseName("product_catalog_acceptance")) {
			database.start();
			List<Long> originalIds;
			long riceId;
			try (var application = startApplication(database, source.toUri(), true)) {
				originalIds = readAllPages(application);
				riceId = assertSearchAndDetails(application);
			}
			// Та же выгрузка повторно импортируется в ту же БД: IDs и количество не меняются.
			try (var application = startApplication(database, source.toUri(), true)) {
				assertThat(readAllPages(application)).containsExactlyElementsOf(originalIds);
				assertThat(assertSearchAndDetails(application)).isEqualTo(riceId);
			}
			// Исходный файл недоступен, импорт выключен. Просмотр работает из сохранённой БД.
			var unavailableSource = temporaryDirectory.resolve("does-not-exist.json").toUri();
			try (var application = startApplication(database, unavailableSource, false)) {
				assertThat(readAllPages(application)).containsExactlyElementsOf(originalIds);
				assertThat(assertSearchAndDetails(application)).isEqualTo(riceId);
			}
		}
	}

	private List<Long> readAllPages(ConfigurableApplicationContext application) throws Exception {
		var ids = new ArrayList<Long>();
		boolean hasNext;
		int page = 0;
		do {
			assertThat(page).as("Постраничный обход должен завершиться, а не повторять первую страницу")
					.isLessThanOrEqualTo((PRODUCT_COUNT + PAGE_SIZE - 1) / PAGE_SIZE);
			var response = getJson(application, "/api/products?query=" + encoded(QUERY) + "&page=" + page + "&size=" + PAGE_SIZE);
			assertThat(response.path("total").asInt()).isEqualTo(PRODUCT_COUNT);
			assertThat(response.path("page").asInt()).isEqualTo(page);
			assertThat(response.path("size").asInt()).isEqualTo(PAGE_SIZE);
			assertThat(response.has("hasNext")).isTrue();
			var items = response.path("items");
			assertThat(items.isArray()).isTrue();
			int expectedCount = Math.min(PAGE_SIZE, PRODUCT_COUNT - page * PAGE_SIZE);
			assertThat(items.size()).isEqualTo(expectedCount);
			for (var item : items) {
				assertThat(item.path("id").asLong()).isPositive();
				assertThat(item.path("originalName").asString()).startsWith("Acceptance fixture");
				ids.add(item.path("id").asLong());
			}
			hasNext = response.path("hasNext").asBoolean();
			assertThat(hasNext).isEqualTo((page + 1) * PAGE_SIZE < PRODUCT_COUNT);
			page++;
		} while (hasNext);
		assertThat(ids).hasSize(PRODUCT_COUNT);
		assertThat(new HashSet<>(ids)).as("Страницы не теряют и не дублируют продукты").hasSize(PRODUCT_COUNT);
		return List.copyOf(ids);
	}

	private long assertSearchAndDetails(ConfigurableApplicationContext application) throws Exception {
		var rice = getJson(application, "/api/products?query=" + encoded("ACCEPTANCE fixture RICE") + "&page=0&size=10");
		assertThat(rice.path("total").asInt()).isEqualTo(2);
		var products = rice.path("items").valueStream().toList();
		assertThat(products).hasSize(2);
		assertThat(products).extracting(item -> item.path("originalName").asString())
				.containsExactlyInAnyOrder("Acceptance fixture rice, dry", "Acceptance fixture rice, cooked");
		var dryRice = products.stream().filter(item -> item.path("source").path("externalId").asString()
				.equals(Long.toString(FIRST_EXTERNAL_ID))).findFirst().orElseThrow();
		long id = dryRice.path("id").asLong();
		var details = getJson(application, "/api/products/" + id);
		assertThat(details.path("id").asLong()).isEqualTo(id);
		assertThat(details.path("originalName").asString()).isEqualTo("Acceptance fixture rice, dry");
		assertThat(details.path("name").asString()).isNotBlank();
		assertThat(details.path("category").asString()).isEqualTo("Cereal Grains and Pasta");
		assertThat(details.path("source").path("code").asString()).isEqualTo("USDA_FDC");
		assertThat(details.path("source").path("name").asString()).contains("USDA", "FoodData Central");
		assertThat(details.path("source").path("dataset").asString()).isEqualTo("SR_LEGACY");
		assertThat(details.path("source").path("externalId").asString()).isEqualTo(Long.toString(FIRST_EXTERNAL_ID));
		assertThat(details.path("source").path("version").asString()).isEqualTo(RELEASE);
		assertThat(details.path("source").path("url").asString())
				.isEqualTo("https://fdc.nal.usda.gov/food-details/" + FIRST_EXTERNAL_ID + "/nutrients");
		assertThat(details.path("per100g").path("energyKcal").decimalValue()).isEqualByComparingTo("300");
		assertThat(details.path("per100g").path("proteinGrams").decimalValue()).isEqualByComparingTo("7");
		assertThat(details.path("per100g").path("fatGrams").decimalValue()).isEqualByComparingTo("0.5");
		assertThat(details.path("per100g").path("carbohydrateGrams").decimalValue()).isEqualByComparingTo("75");
		// Импорт не подтверждает пригодность профиля для конкретного ингредиента рецепта.
		// В выгрузке нет отдельного подтверждённого поля RAW/COOKED/DRY — не придумываем его из названия.
		assertThat(details.has("stateConfirmed")).isTrue();
		assertThat(details.path("stateConfirmed").asBoolean()).isFalse();

		var incompleteSearch = getJson(application, "/api/products?query=" + encoded("образец без белка"));
		assertThat(incompleteSearch.path("total").asInt()).isOne();
		long incompleteId = incompleteSearch.path("items").get(0).path("id").asLong();
		var incomplete = getJson(application, "/api/products/" + incompleteId).path("per100g");
		assertThat(incomplete.has("energyKcal")).isTrue();
		assertThat(incomplete.path("energyKcal").isNull()).as("Отсутствующую энергию не вычисляем из БЖУ").isTrue();
		assertThat(incomplete.has("proteinGrams")).isTrue();
		assertThat(incomplete.path("proteinGrams").isNull()).as("Нет белка в исходных данных — это неизвестное, не ноль").isTrue();
		assertThat(incomplete.path("fatGrams").decimalValue()).isEqualByComparingTo("0");
		assertThat(incomplete.path("carbohydrateGrams").decimalValue()).isEqualByComparingTo("0");
		return id;
	}

	private ConfigurableApplicationContext startApplication(PostgreSQLContainer database, URI source, boolean importEnabled) {
		var application = new SpringApplication(WhatToCookApplication.class);
		application.setRegisterShutdownHook(false);
		return application.run("--server.port=0", "--server.address=127.0.0.1",
				"--spring.datasource.url=" + database.getJdbcUrl(),
				"--spring.datasource.username=" + database.getUsername(),
				"--spring.datasource.password=" + database.getPassword(),
				"--spring.jpa.hibernate.ddl-auto=validate", "--app.images.directory=target/test-product-catalog-images",
				"--app.telegram.enabled=false", "--app.food-assistant.enabled=false",
				"--app.nutrition.catalog-location=classpath:nutrition/products-v1.json",
				"--app.nutrition.import.enabled=" + importEnabled,
				"--app.nutrition.import.format=USDA_SR_LEGACY_JSON",
				"--app.nutrition.import.version=" + RELEASE,
				"--app.nutrition.import.location=" + source);
	}

	private JsonNode getJson(ConfigurableApplicationContext application, String path) throws IOException, InterruptedException {
		int port = ((WebServerApplicationContext) application).getWebServer().getPort();
		var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
				.timeout(Duration.ofSeconds(10)).header("Accept", "application/json").GET().build();
		try (var client = HttpClient.newHttpClient()) {
			var response = client.send(request, HttpResponse.BodyHandlers.ofString());
			assertThat(response.statusCode()).as("Справочник продуктов должен быть доступен через HTTP: %s. Ответ: %s", path, response.body())
					.isEqualTo(200);
			assertThat(response.headers().firstValue("Content-Type").orElse("")).startsWith("application/json");
			return mapper.readTree(response.body());
		}
	}

	private Path writeUsdaFixture() throws IOException {
		var foods = new ArrayList<Map<String, Object>>();
		for (int i = 0; i < PRODUCT_COUNT; i++) {
			String description = switch (i) {
				case 0 -> "Acceptance fixture rice, dry";
				case 1 -> "Acceptance fixture rice, cooked";
				case 2 -> "Acceptance fixture incomplete — образец без белка";
				default -> "Acceptance fixture cereal " + i;
			};
			var nutrients = i == 2 ? List.of(nutrient(1004, "g", "0"), nutrient(1005, "g", "0"))
					: List.of(nutrient(1008, "kcal", i == 1 ? "100" : "300"), nutrient(1003, "g", "7"),
							nutrient(1004, "g", "0.5"), nutrient(1005, "g", "75"),
							nutrient(1062, "kJ", "1300"));
			foods.add(Map.of("fdcId", FIRST_EXTERNAL_ID + i, "dataType", "SR Legacy", "foodClass", "FinalFood",
					"description", description, "publicationDate", "4/1/2019",
					"foodCategory", Map.of("description", "Cereal Grains and Pasta"), "foodNutrients", nutrients,
					"foodPortions", List.of(), "inputFoods", List.of()));
		}
		var path = temporaryDirectory.resolve("synthetic-usda-sr-legacy.json");
		Files.writeString(path, mapper.writeValueAsString(Map.of("SRLegacyFoods", foods)), StandardCharsets.UTF_8);
		return path;
	}

	private Map<String, Object> nutrient(int id, String unit, String amount) {
		return Map.of("type", "FoodNutrient", "nutrient", Map.of("id", id, "unitName", unit), "amount", new BigDecimal(amount));
	}
	private String encoded(String value) { return URLEncoder.encode(value, StandardCharsets.UTF_8); }
}
