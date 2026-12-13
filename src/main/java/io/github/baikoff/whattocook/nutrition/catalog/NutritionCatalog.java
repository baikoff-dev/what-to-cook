package io.github.baikoff.whattocook.nutrition.catalog;

import io.github.baikoff.whattocook.nutrition.model.NutritionProduct;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

@Component
public class NutritionCatalog {
	private final Dataset dataset;

	public NutritionCatalog(ResourceLoader resources, ObjectMapper mapper,
			@Value("${app.nutrition.catalog-location:classpath:nutrition/products-v1.json}") String location) {
		// Справочник локальный: при расчёте нет HTTP-запросов и зависимости от API-ключа.
		if (!location.startsWith("classpath:") && !location.startsWith("file:")) throw new IllegalArgumentException("Справочник должен быть локальным");
		try (var input = resources.getResource(location).getInputStream()) {
			var bytes = input.readNBytes(2_000_001);
			if (bytes.length > 2_000_000) throw new IllegalArgumentException("Справочник слишком большой");
			dataset = mapper.readValue(new String(bytes, StandardCharsets.UTF_8), Dataset.class);
		} catch (IOException | RuntimeException exception) {
			throw new IllegalStateException("Не удалось загрузить локальный справочник КБЖУ", exception);
		}
		if (dataset.schemaVersion() != 1 || dataset.datasetVersion() == null || dataset.datasetVersion().isBlank()
				|| dataset.products().isEmpty() || dataset.products().size() > 1000) throw new IllegalArgumentException("Некорректная версия справочника");
		var codes = new HashSet<String>();
		for (var product : dataset.products()) {
			if (!codes.add(product.code())) throw new IllegalArgumentException("Код продукта повторяется");
		}
	}

	public List<NutritionProduct> search(String query) {
		if (query == null || query.isBlank() || query.length() > 200) return List.of();
		var words = normalize(query).split("\\s+");
		return dataset.products().stream().filter(product -> {
			var name = normalize(product.nameRu());
			for (var word : words) if (!name.contains(word)) return false;
			return true;
		}).limit(8).toList();
	}

	public String version() { return dataset.datasetVersion(); }
	private String normalize(String value) { return value.strip().toLowerCase(Locale.ROOT).replace('ё', 'е'); }
	public record Dataset(int schemaVersion, String datasetVersion, List<NutritionProduct> products) {
		public Dataset { products = List.copyOf(products); }
	}
}
