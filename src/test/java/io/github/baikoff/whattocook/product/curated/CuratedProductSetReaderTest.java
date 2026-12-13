package io.github.baikoff.whattocook.product.curated;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.DefaultResourceLoader;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

class CuratedProductSetReaderTest {
	private final ObjectMapper mapper = new ObjectMapper();
	private final CuratedProductSetReader reader = new CuratedProductSetReader(new DefaultResourceLoader(), mapper);

	@Test void parsesPreparedTextWithoutNutritionOrInventedHumanReview() {
		var set = parse(fixture());
		assertThat(set.version()).isEqualTo("reader-fixture-v1");
		assertThat(set.fileHash()).matches("[0-9a-f]{64}");
		assertThat(set.products()).hasSize(1);
		assertThat(set.products().getFirst().nameRu()).isEqualTo("Молоко 2% жирности");
	}
	@Test void rejectsChangedNumbers() {
		var json = fixture();
		((ObjectNode) json.path("products").get(0)).put("nameRu", "Молоко 5% жирности");
		assertThatThrownBy(() -> parse(json)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("числа");
	}
	@Test void acceptsRussianDecimalComma() {
		var json = fixture();
		var product = (ObjectNode) json.path("products").get(0);
		product.put("originalName", "Milk, 3.25% fat").put("nameRu", "Молоко 3,25% жирности");
		assertThat(parse(json).products().getFirst().nameRu()).contains("3,25%");
	}
	@Test void rejectsDuplicates() {
		var json = fixture();
		json.withArray("products").add(json.path("products").get(0).deepCopy());
		assertThatThrownBy(() -> parse(json)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("повторяется");
	}
	@Test void rejectsNutrientInjectionAndUnsupportedFields() {
		for (var key : List.of("per100g", "reviewed", "model", "stateConfirmed")) {
			var json = fixture();
			((ObjectNode) json.path("products").get(0)).put(key, "не допускается");
			assertThatThrownBy(() -> parse(json)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("поля");
		}
	}
	@Test void rejectsNonRussianNamesAndControlCharacters() {
		for (var text : List.of("Milk 2%", "Молоко 2%\nскрытая строка", "")) {
			var json = fixture();
			((ObjectNode) json.path("products").get(0)).put("nameRu", text);
			assertThatThrownBy(() -> parse(json)).isInstanceOf(IllegalArgumentException.class);
		}
	}
	@Test void rejectsUnknownOrOverflowedSchemaVersionsAndTrailingJson() {
		for (long version : new long[] {2, 4_294_967_297L}) {
			var json = fixture().put("schemaVersion", version);
			assertThatThrownBy(() -> parse(json)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("версия");
		}
		assertThatThrownBy(() -> reader.parse((mapper.writeValueAsString(fixture()) + " {}").getBytes(java.nio.charset.StandardCharsets.UTF_8)))
				.isInstanceOf(RuntimeException.class);
	}
	@Test void neverDownloadsDictionaryFromNetwork() {
		for (var location : List.of("https://example.org/set.json", "file://example.org/share/set.json")) {
			assertThatThrownBy(() -> reader.read(location)).isInstanceOf(IllegalArgumentException.class);
		}
	}
	@Test void rejectsEmptyAndOversizedInput() {
		assertThatThrownBy(() -> reader.parse(new byte[0])).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> reader.parse(new byte[2 * 1024 * 1024 + 1])).isInstanceOf(IllegalArgumentException.class);
	}
	@Test void shippedSetHasEightyDistinctProfilesAndRetainsCoreSourceBindings() throws Exception {
		var set = reader.read("classpath:nutrition/products-ru-basic-v1.json");
		assertThat(set.products()).hasSize(80);
		assertThat(set.products()).extracting(CuratedProductSet.Entry::externalId).doesNotHaveDuplicates();
		assertThat(set.source()).isEqualTo(new CuratedProductSet.Source("USDA_FDC", "SR_LEGACY", "usda-sr-legacy-2018-04"));
		var byId = set.products().stream().collect(java.util.stream.Collectors.toMap(CuratedProductSet.Entry::externalId, entry -> entry));
		try (var input = getClass().getResourceAsStream("/nutrition/products-v1.json")) {
			for (var core : mapper.readTree(input).path("products")) {
				var id = core.path("code").asString().replace("USDA_", "");
				assertThat(byId).containsKey(id);
				assertThat(core.path("source").path("reference").asString()).endsWith(byId.get(id).originalName());
			}
		}
		assertThat(byId.get("168877").nameRu()).contains("сырой");
		assertThat(byId.get("168878").nameRu()).contains("приготовленный");
	}
	private CuratedProductSet parse(ObjectNode node) { return reader.parse(mapper.writeValueAsBytes(node)); }
	private ObjectNode fixture() {
		return (ObjectNode) mapper.valueToTree(Map.of("schemaVersion", 1, "datasetVersion", "reader-fixture-v1",
				"source", Map.of("code", "USDA_FDC", "dataset", "SR_LEGACY", "version", "reader-source-v1"),
				"products", List.of(Map.of("externalId", "94000001", "originalName", "Milk, 2% fat",
						"originalCategory", "Dairy and Egg Products", "nameRu", "Молоко 2% жирности",
						"categoryRu", "Молочные продукты и яйца", "aliases", List.of("молоко")))));
	}
}
