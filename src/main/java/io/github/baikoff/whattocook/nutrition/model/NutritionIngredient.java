package io.github.baikoff.whattocook.nutrition.model;

import java.util.Objects;

public record NutritionIngredient(int index, String name, NutritionProduct product, ConfirmedMass mass) {
	public NutritionIngredient {
		if (index < 0 || index >= 50 || name == null || name.isBlank()) throw new IllegalArgumentException("Некорректный ингредиент расчёта");
		Objects.requireNonNull(mass);
	}
}
