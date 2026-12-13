package io.github.baikoff.whattocook.test.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.baikoff.whattocook.product.importer.ProductImportService;
import io.github.baikoff.whattocook.product.service.ProductCatalogService;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;

class ProductImportIntegrationTest extends AbstractIntegrationTest {
	private static final String FORMAT = "USDA_SR_LEGACY_JSON";
	private static final String V1 = "catalog-integration-v1";
	private static final String V2 = "catalog-integration-v2";
	@Autowired private ProductImportService importer;
	@Autowired private ProductCatalogService catalog;
	@Autowired private JdbcTemplate jdbc;
	@TempDir private Path directory;
	private final ObjectMapper mapper = new ObjectMapper();

	@BeforeEach
	@AfterEach
	void clearOwnData() {
		jdbc.update("UPDATE nutrition_products SET current_revision_id = NULL WHERE external_id LIKE '9100%'");
		jdbc.update("DELETE FROM nutrition_product_revisions WHERE product_id IN (SELECT id FROM nutrition_products WHERE external_id LIKE '9100%')");
		jdbc.update("DELETE FROM nutrition_products WHERE external_id LIKE '9100%'");
		jdbc.update("DELETE FROM nutrition_catalog_imports WHERE source_version LIKE 'catalog-integration-%'");
	}

	@Test
	@DisplayName("Новая версия хранит историю; повтор старой не откатывает актуальные данные и не создаёт дубликаты")
	void newReleaseKeepsHistoryAndOldRepeatDoesNotRevertCurrent() throws Exception {
		var firstFile = file("first", List.of(food(0, 300)));
		assertThat(importer.importFile(firstFile, FORMAT, V1).repeated()).isFalse();
		long id = catalog.search("ProductImportFixture", 0, 10).items().getFirst().id();
		importer.importFile(file("second", List.of(food(0, 250))), FORMAT, V2);
		assertThat(importer.importFile(firstFile, FORMAT, V1).repeated()).isTrue();
		var current = catalog.findById(id);
		assertThat(current.source().version()).isEqualTo(V2);
		assertThat(current.per100g().energyKcal()).isEqualByComparingTo("250");
		assertThat(countProducts()).isOne();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM nutrition_product_revisions WHERE product_id = ?", Integer.class, id)).isEqualTo(2);
	}

	@Test
	@DisplayName("Ошибка в конце файла откатывает уже записанный пакет продуктов")
	void malformedTailRollsBackEarlierBatches() throws Exception {
		var foods = IntStream.range(0, 251).mapToObj(index -> food(index, 100)).toList();
		var path = directory.resolve("broken.json");
		var json = mapper.writeValueAsString(Map.of("SRLegacyFoods", foods));
		Files.writeString(path, json.substring(0, json.length() - 2) + ",broken]}", StandardCharsets.UTF_8);
		assertThatThrownBy(() -> importer.importFile(path.toUri().toString(), FORMAT, V1)).isInstanceOf(RuntimeException.class);
		assertThat(countProducts()).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM nutrition_catalog_imports WHERE source_version = ?", Integer.class, V1)).isZero();
	}

	@Test
	@DisplayName("Изменение данных под прежним номером версии не перезаписывает историю")
	void changedValuesUnderSameReleaseAreRejected() throws Exception {
		importer.importFile(file("first", List.of(food(0, 300))), FORMAT, V1);
		var changedFile = file("changed", List.of(food(0, 250)));
		assertThatThrownBy(() -> importer.importFile(changedFile, FORMAT, V1)).isInstanceOf(IllegalArgumentException.class);
		assertThat(catalog.search("ProductImportFixture", 0, 10).items().getFirst().per100g().energyKcal()).isEqualByComparingTo("300");
	}

	@Test
	@DisplayName("Расширенный файл с прежней версией откатывает новые записи при конфликте отпечатка выгрузки")
	void changedWholeFileRollsBackNewRows() throws Exception {
		importer.importFile(file("first", List.of(food(0, 300))), FORMAT, V1);
		var extended = file("extended", List.of(food(0, 300), food(1, 200)));
		assertThatThrownBy(() -> importer.importFile(extended, FORMAT, V1)).isInstanceOf(IllegalArgumentException.class);
		assertThat(countProducts()).isOne();
	}

	@Test
	@DisplayName("Одновременные импорты одной выгрузки сохраняют один набор продуктов")
	void concurrentImportsAreSerializedAndIdempotent() throws Exception {
		var source = file("parallel", List.of(food(0, 300)));
		var start = new CountDownLatch(1);
		try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
			var first = pool.submit(() -> { start.await(); return importer.importFile(source, FORMAT, V1); });
			var second = pool.submit(() -> { start.await(); return importer.importFile(source, FORMAT, V1); });
			start.countDown();
			assertThat(List.of(first.get(15, TimeUnit.SECONDS).repeated(), second.get(15, TimeUnit.SECONDS).repeated()))
					.containsExactlyInAnyOrder(false, true);
		}
		assertThat(countProducts()).isOne();
	}

	@Test
	@DisplayName("Импорт принимает только явный локальный файл, известный формат и корректную версию")
	void rejectsRemoteSourcesAndInvalidOptions() {
		for (var source : List.of("https://example.org/data.json", "file://example.org/share/data.json", "classpath:data.json", "file:///does-not-exist.json")) {
			assertThatThrownBy(() -> importer.importFile(source, FORMAT, V1)).isInstanceOf(IllegalArgumentException.class);
		}
		assertThatThrownBy(() -> importer.importFile("file:///unused.json", "UNKNOWN", V1)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> importer.importFile("file:///unused.json", FORMAT, "")).isInstanceOf(IllegalArgumentException.class);
		assertThat(countProducts()).isZero();
	}

	@Test
	@DisplayName("Поиск сохраняет разные записи с одинаковым названием и понимает регистр и е/ё")
	void searchPreservesVariantsAndNormalizesCyrillic() throws Exception {
		var first = new java.util.HashMap<>(food(0, 300));
		first.put("description", "ProductImportFixture Свёкла");
		var second = new java.util.HashMap<>(first);
		second.put("fdcId", 91000001);
		importer.importFile(file("cyrillic", List.of(first, second)), FORMAT, V1);
		assertThat(catalog.search("СВЕКЛА", 0, 10).items()).hasSize(2);
		assertThat(catalog.search("ProductImportFixture %", 0, 10).items()).isEmpty();
		assertThat(catalog.search("ProductImportFixture _", 0, 10).items()).isEmpty();
	}

	@Test
	@DisplayName("HTTP API ограничивает размеры запросов, отдаёт JSON-ошибки и не исполняет специальные символы поиска")
	void apiValidatesParametersAndEscapesSearch() throws Exception {
		for (var query : List.of("page=-1", "size=0", "size=101", "page=abc", "query=" + "a".repeat(201))) {
			var response = get("/api/products?" + query);
			assertThat(response.statusCode()).isEqualTo(400);
			assertThat(mapper.readTree(response.body()).path("message").asString()).isNotBlank();
		}
		assertThat(get("/api/products/9223372036854775807").statusCode()).isEqualTo(404);
		assertThat(get("/api/products/-1").statusCode()).isEqualTo(400);
		var injected = get("/api/products?query=" + URLEncoder.encode("%' OR 1=1 --", StandardCharsets.UTF_8));
		assertThat(injected.statusCode()).isEqualTo(200);
		assertThat(mapper.readTree(injected.body()).path("total").asLong()).isZero();
	}

	private int countProducts() { return jdbc.queryForObject("SELECT count(*) FROM nutrition_products WHERE external_id LIKE '9100%'", Integer.class); }
	private String file(String name, List<? extends Map<String, Object>> foods) throws Exception {
		var path = directory.resolve(name + ".json");
		Files.writeString(path, mapper.writeValueAsString(Map.of("SRLegacyFoods", foods)), StandardCharsets.UTF_8);
		return path.toUri().toString();
	}
	private Map<String, Object> food(int index, int energy) {
		return Map.of("fdcId", 91000000 + index, "dataType", "SR Legacy", "description", "ProductImportFixture " + index,
				"foodNutrients", List.of(Map.of("nutrient", Map.of("id", 1008, "unitName", "kcal"), "amount", energy)));
	}
}
