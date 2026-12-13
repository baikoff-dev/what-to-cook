package io.github.baikoff.whattocook.product.service.model;

import io.github.baikoff.whattocook.nutrition.model.NutritionValues;
import java.time.LocalDate;

public record ProductCatalogItem(long id, String name, String nameRu, String originalName, String category,
		String state, boolean stateConfirmed, NutritionValues per100g, Source source,
		String originalCategory, Translation translation) {
	public record Translation(String method, String model, boolean reviewed, String catalogVersion) {}
	public record Source(String code, String name, String dataset, String externalId, String version,
			String url, LocalDate publicationDate) {}
}
