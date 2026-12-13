package io.github.baikoff.whattocook.test.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.baikoff.whattocook.product.curated.CuratedProductSetConflictException;
import io.github.baikoff.whattocook.product.curated.CuratedProductSetService;
import io.github.baikoff.whattocook.product.importer.ProductImportService;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

class CuratedProductSetIntegrationTest extends AbstractIntegrationTest {
	private static final String VERSION = "curated-guard-set-v1";
	private static final String SOURCE = "curated-guard-source-v1";
	private final ObjectMapper mapper = new ObjectMapper();
	@Autowired private ProductImportService importer;
	@Autowired private CuratedProductSetService curated;
	@Autowired private JdbcTemplate jdbc;
	@TempDir private Path directory;
	@BeforeEach @AfterEach void clearOwnData() {
		jdbc.update("DELETE FROM nutrition_product_translations WHERE revision_id IN (SELECT id FROM nutrition_product_revisions WHERE product_id IN (SELECT id FROM nutrition_products WHERE external_id IN ('94000001','94000002')))");
		jdbc.update("DELETE FROM nutrition_translation_catalogs WHERE version LIKE 'curated-guard-%'");
		jdbc.update("UPDATE nutrition_products SET current_revision_id=NULL WHERE external_id IN ('94000001','94000002')");
		jdbc.update("DELETE FROM nutrition_product_revisions WHERE product_id IN (SELECT id FROM nutrition_products WHERE external_id IN ('94000001','94000002'))");
		jdbc.update("DELETE FROM nutrition_products WHERE external_id IN ('94000001','94000002')");
		jdbc.update("DELETE FROM nutrition_catalog_imports WHERE source_version LIKE 'curated-guard-%'");
	}
	@Test void wrongLastSourceDescriptionDoesNotPublishFirstTranslation() throws Exception {
		seedSource();
		var set = set();
		((ObjectNode) set.path("products").get(1)).put("originalName", "Wrong original name");
		assertThatThrownBy(() -> curated.apply(file("wrong", set))).isInstanceOf(CuratedProductSetConflictException.class);
		assertThat(translationCount()).isZero();
		assertThat(jdbc.queryForObject("SELECT count(*) FROM nutrition_translation_catalogs WHERE version=?", Integer.class, VERSION)).isZero();
	}
	@Test void changedDictionaryUnderSameVersionCannotOverwriteStoredText() throws Exception {
		seedSource();
		curated.apply(file("first", set()));
		var changed = set();
		((ObjectNode) changed.path("products").get(0)).put("nameRu", "Другое название продукта");
		assertThatThrownBy(() -> curated.apply(file("changed", changed)))
				.isInstanceOf(CuratedProductSetConflictException.class).hasMessageContaining("новую версию");
		assertThat(name("94000001")).isEqualTo("Рис, сухой");
		assertThat(translationCount()).isEqualTo(2);
	}
	@Test void repeatedSetPreservesUserEditedTranslation() throws Exception {
		seedSource();
		var location = file("first", set());
		curated.apply(location);
		jdbc.update("UPDATE nutrition_product_translations SET name_ru='Название пользователя',reviewed=true WHERE revision_id=(SELECT current_revision_id FROM nutrition_products WHERE external_id='94000001')");
		var repeat = curated.apply(location);
		assertThat(repeat.applied()).isZero();
		assertThat(repeat.preserved()).isEqualTo(2);
		assertThat(repeat.repeated()).isTrue();
		assertThat(name("94000001")).isEqualTo("Название пользователя");
	}
	@Test void mismatchedSourceVersionDoesNotCreateCatalog() throws Exception {
		seedSource();
		var wrong = set();
		((ObjectNode) wrong.path("source")).put("version", "other-source-v2");
		assertThatThrownBy(() -> curated.apply(file("wrong-version", wrong)))
				.isInstanceOf(CuratedProductSetConflictException.class).hasMessageContaining("версия");
		assertThat(translationCount()).isZero();
	}
	@Test void unreviewedMachineTextCanBeReplacedButReviewedTextIsPreserved() throws Exception {
		seedSource();
		jdbc.update("INSERT INTO nutrition_product_translations(revision_id,name_ru,model,prompt_version,reviewed) SELECT current_revision_id,'Старый перевод','test-model','test-prompt',external_id='94000002' FROM nutrition_products WHERE external_id IN ('94000001','94000002')");
		var applied = curated.apply(file("replace", set()));
		assertThat(applied.applied()).isOne();
		assertThat(applied.preserved()).isOne();
		assertThat(name("94000001")).isEqualTo("Рис, сухой");
		assertThat(name("94000002")).isEqualTo("Старый перевод");
	}
	private String name(String externalId) { return jdbc.queryForObject("SELECT t.name_ru FROM nutrition_products p JOIN nutrition_product_translations t ON t.revision_id=p.current_revision_id WHERE p.external_id=?", String.class, externalId); }
	private int translationCount() { return jdbc.queryForObject("SELECT count(*) FROM nutrition_product_translations t JOIN nutrition_product_revisions r ON r.id=t.revision_id JOIN nutrition_products p ON p.id=r.product_id WHERE p.external_id IN ('94000001','94000002')", Integer.class); }
	private String file(String name, ObjectNode content) throws Exception {
		var path = directory.resolve(name + ".json");
		Files.writeString(path, mapper.writeValueAsString(content));
		return path.toUri().toString();
	}
	private void seedSource() throws Exception {
		var foods = List.of("Guard rice, dry", "Guard rice, cooked");
		var records = java.util.stream.IntStream.range(0, 2).mapToObj(index -> Map.of(
				"fdcId", 94_000_001 + index, "dataType", "SR Legacy", "description", foods.get(index),
				"publicationDate", "4/1/2019", "foodCategory", Map.of("description", "Cereal Grains and Pasta"),
				"foodNutrients", List.of(Map.of("nutrient", Map.of("id", 1008, "unitName", "kcal"), "amount", 300)))).toList();
		importer.importFile(file("source", (ObjectNode) mapper.valueToTree(Map.of("SRLegacyFoods", records))), "USDA_SR_LEGACY_JSON", SOURCE);
	}
	private ObjectNode set() {
		return (ObjectNode) mapper.valueToTree(Map.of("schemaVersion", 1, "datasetVersion", VERSION,
				"source", Map.of("code", "USDA_FDC", "dataset", "SR_LEGACY", "version", SOURCE),
				"products", java.util.stream.IntStream.range(0, 2).mapToObj(index -> Map.of(
						"externalId", Integer.toString(94_000_001 + index), "originalName", index == 0 ? "Guard rice, dry" : "Guard rice, cooked",
						"originalCategory", "Cereal Grains and Pasta", "nameRu", index == 0 ? "Рис, сухой" : "Рис, приготовленный",
						"categoryRu", "Крупы и макаронные изделия", "aliases", List.of("рис"))).toList()));
	}
}
