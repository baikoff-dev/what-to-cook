package io.github.baikoff.whattocook.nutrition.model;

import java.math.BigDecimal;
import java.util.List;

public record NutritionSnapshot(int algorithmVersion, long batchId, String dish,
		List<NutritionIngredient> ingredients, Totals totals) {
	public NutritionSnapshot { ingredients = List.copyOf(ingredients); }

	public record Totals(BigDecimal energyKcal, BigDecimal proteinGrams, BigDecimal fatGrams,
			BigDecimal carbohydrateGrams, int energyCovered, int proteinCovered, int fatCovered,
			int carbohydrateCovered, int ingredientCount, boolean approximate) {
		public boolean complete() {
			return ingredientCount > 0 && energyCovered == ingredientCount && proteinCovered == ingredientCount
					&& fatCovered == ingredientCount && carbohydrateCovered == ingredientCount;
		}
	}
}
