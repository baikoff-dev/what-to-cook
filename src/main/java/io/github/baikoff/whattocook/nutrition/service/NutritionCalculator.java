package io.github.baikoff.whattocook.nutrition.service;

import io.github.baikoff.whattocook.nutrition.model.NutritionIngredient;
import io.github.baikoff.whattocook.nutrition.model.NutritionSnapshot;
import java.math.BigDecimal;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
public class NutritionCalculator {
	public NutritionSnapshot calculate(long batchId, String dish, List<NutritionIngredient> ingredients) {
		if (batchId <= 0 || dish == null || dish.isBlank() || ingredients.isEmpty() || ingredients.size() > 50) {
			throw new IllegalArgumentException("Некорректный состав для расчёта");
		}
		var sums = new BigDecimal[4];
		var covered = new int[4];
		boolean approximate = false;
		for (int i = 0; i < ingredients.size(); i++) {
			var ingredient = ingredients.get(i);
			if (ingredient.index() != i) throw new IllegalArgumentException("Нарушен порядок ингредиентов");
			approximate |= ingredient.mass().approximate();
			if (ingredient.product() == null || ingredient.mass().grams() == null) continue;
			var values = ingredient.product().per100g();
			var nutrients = new BigDecimal[] {values.energyKcal(), values.proteinGrams(), values.fatGrams(), values.carbohydrateGrams()};
			for (int n = 0; n < nutrients.length; n++) {
				if (nutrients[n] == null) continue;
				// Точное десятичное умножение; округление — только при показе результата.
				var contribution = nutrients[n].multiply(ingredient.mass().grams()).movePointLeft(2);
				sums[n] = sums[n] == null ? contribution : sums[n].add(contribution);
				covered[n]++;
			}
		}
		return new NutritionSnapshot(1, batchId, dish, ingredients, new NutritionSnapshot.Totals(
				sums[0], sums[1], sums[2], sums[3], covered[0], covered[1], covered[2], covered[3], ingredients.size(), approximate));
	}
}
