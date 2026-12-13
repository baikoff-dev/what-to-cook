package io.github.baikoff.whattocook.product.repository;

import io.github.baikoff.whattocook.product.domain.ImportedProduct;
import io.github.baikoff.whattocook.product.domain.ProductImportConflictException;
import java.sql.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class ProductImportRepository {
	private final JdbcTemplate jdbc;
	private final NamedParameterJdbcTemplate named;
	public ProductImportRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; this.named = new NamedParameterJdbcTemplate(jdbc); }

	public void lockImports() { jdbc.execute("SELECT pg_advisory_xact_lock(6041202)"); }

	public void saveBatch(String version, List<ImportedProduct> products) {
		var before = hashes(version, products);
		jdbc.batchUpdate("""
				INSERT INTO nutrition_products (source_code, source_name, dataset, external_id)
				VALUES ('USDA_FDC', 'USDA FoodData Central', 'SR_LEGACY', ?)
				ON CONFLICT (source_code, dataset, external_id) DO NOTHING
				""", products.stream().map(product -> new Object[] {product.externalId()}).toList());
		jdbc.batchUpdate("""
				INSERT INTO nutrition_product_revisions (product_id, source_version, original_name, category, publication_date,
				    source_url, energy_kcal, protein_grams, fat_grams, carbohydrate_grams, content_hash)
				SELECT p.id, ?, ?, ?, ?, ?, ?, ?, ?, ?, ? FROM nutrition_products p
				WHERE p.source_code = 'USDA_FDC' AND p.dataset = 'SR_LEGACY' AND p.external_id = ?
				ON CONFLICT (product_id, source_version) DO NOTHING
				""", products.stream().map(product -> new Object[] {version, product.originalName(), product.category(),
				product.publicationDate() == null ? null : Date.valueOf(product.publicationDate()), product.sourceUrl(),
				product.per100g().energyKcal(), product.per100g().proteinGrams(), product.per100g().fatGrams(),
				product.per100g().carbohydrateGrams(), product.contentHash(), product.externalId()}).toList());
		var after = hashes(version, products);
		for (var product : products) {
			if (!product.contentHash().equals(after.get(product.externalId()))) {
				throw new ProductImportConflictException("Версия источника уже существует с другими данными. Укажи новую версию");
			}
		}
		// Повтор старой версии не откатывает указатель на более новую, уже импортированную версию.
		var newRevisions = products.stream().filter(product -> !before.containsKey(product.externalId())).toList();
		if (!newRevisions.isEmpty()) jdbc.batchUpdate("""
				UPDATE nutrition_products p SET current_revision_id = r.id FROM nutrition_product_revisions r
				WHERE r.product_id = p.id AND r.source_version = ? AND p.source_code = 'USDA_FDC'
				AND p.dataset = 'SR_LEGACY' AND p.external_id = ?
				""", newRevisions.stream().map(product -> new Object[] {version, product.externalId()}).toList());
	}

	private Map<String, String> hashes(String version, List<ImportedProduct> products) {
		var hashes = new HashMap<String, String>();
		named.query("""
				SELECT p.external_id, r.content_hash FROM nutrition_products p
				JOIN nutrition_product_revisions r ON r.product_id = p.id
				WHERE p.source_code = 'USDA_FDC' AND p.dataset = 'SR_LEGACY' AND r.source_version = :version
				AND p.external_id IN (:ids)
				""", Map.of("version", version, "ids", products.stream().map(ImportedProduct::externalId).toList()),
				(org.springframework.jdbc.core.RowCallbackHandler) result -> hashes.put(result.getString(1), result.getString(2)));
		return hashes;
	}

	public boolean complete(String version, String fileHash, int count) {
		var previous = jdbc.query("""
				SELECT file_hash, record_count FROM nutrition_catalog_imports
				WHERE source_code = 'USDA_FDC' AND dataset = 'SR_LEGACY' AND source_version = ?
				""", (row, index) -> new ImportStamp(row.getString(1), row.getInt(2)), version);
		if (!previous.isEmpty()) {
			var stamp = previous.getFirst();
			if (!stamp.hash().equals(fileHash) || stamp.count() != count) {
				throw new ProductImportConflictException("Содержимое файла изменилось без новой версии источника");
			}
			return true;
		}
		jdbc.update("""
				INSERT INTO nutrition_catalog_imports (source_code, dataset, source_version, file_hash, record_count)
				VALUES ('USDA_FDC', 'SR_LEGACY', ?, ?, ?)
				""", version, fileHash, count);
		return false;
	}
	private record ImportStamp(String hash, int count) {}
}
