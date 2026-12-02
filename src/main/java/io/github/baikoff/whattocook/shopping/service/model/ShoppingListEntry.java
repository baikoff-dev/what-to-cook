package io.github.baikoff.whattocook.shopping.service.model;

import java.math.BigDecimal;

import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;

public record ShoppingListEntry(
		Long id,
		String ingredientName,
		BigDecimal amount,
		MeasurementUnit unit,
		boolean purchased) {
}
