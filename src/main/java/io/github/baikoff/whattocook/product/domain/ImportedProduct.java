package io.github.baikoff.whattocook.product.domain;

import io.github.baikoff.whattocook.nutrition.model.NutritionValues;
import java.time.LocalDate;
import java.util.Objects;

/** Исходная справочная запись, не подтверждённое соответствие ингредиенту рецепта. */
public record ImportedProduct(String externalId, String originalName, String category,
		LocalDate publicationDate, NutritionValues per100g, String contentHash) {
	public ImportedProduct {
		if (externalId == null || !externalId.matches("[1-9][0-9]{0,17}") || originalName == null
				|| originalName.isBlank() || originalName.length() > 1000 || (category != null && category.length() > 300)
				|| contentHash == null || !contentHash.matches("[a-f0-9]{64}")) {
			throw new IllegalArgumentException("Некорректная запись продукта USDA");
		}
		Objects.requireNonNull(per100g);
	}
	public String sourceUrl() { return "https://fdc.nal.usda.gov/food-details/" + externalId + "/nutrients"; }
}
