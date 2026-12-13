package io.github.baikoff.whattocook.nutrition.model;

import java.math.BigDecimal;

/** Неизвестный показатель — null; известный ноль — BigDecimal.ZERO. */
public record NutritionValues(BigDecimal energyKcal, BigDecimal proteinGrams,
		BigDecimal fatGrams, BigDecimal carbohydrateGrams) {
	public NutritionValues {
		for (var value : new BigDecimal[] {energyKcal, proteinGrams, fatGrams, carbohydrateGrams}) {
			if (value != null && (value.signum() < 0 || value.compareTo(new BigDecimal("10000")) > 0
					|| value.scale() > 8)) throw new IllegalArgumentException("Некорректная пищевая ценность");
		}
	}
}
