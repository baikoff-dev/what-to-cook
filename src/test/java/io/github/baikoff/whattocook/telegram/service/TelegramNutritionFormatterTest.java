package io.github.baikoff.whattocook.telegram.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.baikoff.whattocook.nutrition.model.ConfirmedMass;
import io.github.baikoff.whattocook.nutrition.model.NutritionIngredient;
import io.github.baikoff.whattocook.nutrition.model.NutritionProduct;
import io.github.baikoff.whattocook.nutrition.model.NutritionValues;
import io.github.baikoff.whattocook.nutrition.service.NutritionCalculator;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TelegramNutritionFormatterTest {
	@Test
	@DisplayName("Малая ненулевая величина не отображается нулём, исходная масса не округляется")
	void smallValueIsNotPresentedAsZero() {
		var product = new NutritionProduct("TEST", "Условный продукт", NutritionProduct.FoodState.DRY,
				new NutritionValues(new BigDecimal("100"), null, BigDecimal.ZERO, null),
				new NutritionProduct.Source("Тест", "fixture", "https://example.org/food", "v1"));
		var result = new NutritionCalculator().calculate(1, "Еда", List.of(new NutritionIngredient(0, "Продукт", product,
				new ConfirmedMass(new BigDecimal("0.001"), true))));
		var text = new TelegramNutritionFormatter().calculation(result, false);
		assertThat(text).contains("Частичный", "Энергия: <0.01 ккал", "Белки: неизвестно", "Жиры: 0 г",
				"0.001 г", "приблизительный", "отсутствуют некоторые показатели");
	}
}
