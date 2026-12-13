package io.github.baikoff.whattocook.product.repository;

import io.github.baikoff.whattocook.nutrition.model.NutritionValues;
import io.github.baikoff.whattocook.product.service.model.ProductCatalogItem;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

@Repository
public class ProductCatalogRepository {
	private static final String FROM = " FROM nutrition_products p JOIN nutrition_product_revisions r ON r.id = p.current_revision_id "
			+ "LEFT JOIN nutrition_product_translations t ON t.revision_id = r.id ";
	private static final String SELECT = "SELECT p.*, r.*, coalesce(p.name_ru, t.name_ru) AS display_name_ru, "
			+ "coalesce(t.category_ru, r.category) AS display_category, t.model AS translation_model, t.reviewed AS translation_reviewed, "
			+ "t.method AS translation_method, t.catalog_version AS translation_catalog_version ";
	private static final RowMapper<ProductCatalogItem> ROW = (result, row) -> {
		var originalName = result.getString("original_name");
		var nameRu = result.getString("display_name_ru");
		var model = result.getString("translation_model");
		var state = result.getString("state");
		return new ProductCatalogItem(result.getLong("product_id"), nameRu == null ? originalName : nameRu, nameRu,
				originalName, result.getString("display_category"), state, state != null,
				new NutritionValues(result.getBigDecimal("energy_kcal"), result.getBigDecimal("protein_grams"),
						result.getBigDecimal("fat_grams"), result.getBigDecimal("carbohydrate_grams")),
				new ProductCatalogItem.Source(result.getString("source_code"), result.getString("source_name"),
						result.getString("dataset"), result.getString("external_id"), result.getString("source_version"),
						result.getString("source_url"), result.getObject("publication_date", LocalDate.class)),
				result.getString("category"), result.getString("translation_method") == null || result.getString("name_ru") != null ? null
						: new ProductCatalogItem.Translation(result.getString("translation_method"), model,
								result.getBoolean("translation_reviewed"), result.getString("translation_catalog_version")));
	};
	private final JdbcTemplate jdbc;
	public ProductCatalogRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	public SearchResult search(List<String> words, long offset, int size, boolean russianSet) {
		var where = new StringBuilder(" WHERE TRUE ");
		if (russianSet) where.append(" AND t.method = 'CURATED' ");
		var parameters = new ArrayList<Object>();
		for (var word : words) {
			where.append(" AND replace(lower(coalesce(p.name_ru, '') || ' ' || coalesce(t.name_ru, '') || ' ' || "
					+ "coalesce(t.aliases, '') || ' ' || r.original_name), 'ё', 'е') LIKE ? ESCAPE '!' ");
			parameters.add("%" + word.replace("!", "!!").replace("%", "!%").replace("_", "!_") + "%");
		}
		long total = jdbc.queryForObject("SELECT count(*)" + FROM + where, Long.class, parameters.toArray());
		parameters.add(size);
		parameters.add(offset);
		var items = jdbc.query(SELECT + FROM + where + " ORDER BY p.id LIMIT ? OFFSET ?", ROW, parameters.toArray());
		return new SearchResult(items, total);
	}

	public Optional<ProductCatalogItem> findById(long id) {
		return jdbc.query(SELECT + FROM + "WHERE p.id = ?", ROW, id).stream().findFirst();
	}
	public record SearchResult(List<ProductCatalogItem> items, long total) {}
}
