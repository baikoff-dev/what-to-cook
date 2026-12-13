package io.github.baikoff.whattocook.nutrition.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.baikoff.whattocook.nutrition.model.ConfirmedMass;
import io.github.baikoff.whattocook.nutrition.model.NutritionIngredient;
import io.github.baikoff.whattocook.nutrition.model.NutritionProduct;
import io.github.baikoff.whattocook.nutrition.model.NutritionValues;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class NutritionCalculatorTest {
	private final NutritionCalculator calculator = new NutritionCalculator();

	@Test
	@DisplayName("Энергия берётся из источника, промежуточные десятичные значения не округляются")
	void decimalArithmeticKeepsSourceEnergy() {
		var profile = product(new NutritionValues(bd("300.123"), bd("10.123"), bd("1.234"), bd("60.321")));
		var totals = calculator.calculate(1, "Еда", List.of(row(0, profile, "33.333", false), row(1, profile, "66.667", true))).totals();
		assertThat(totals.energyKcal()).isEqualByComparingTo("300.123");
		assertThat(totals.proteinGrams()).isEqualByComparingTo("10.123");
		assertThat(totals.fatGrams()).isEqualByComparingTo("1.234");
		assertThat(totals.carbohydrateGrams()).isEqualByComparingTo("60.321");
		assertThat(totals.complete()).isTrue();
		assertThat(totals.approximate()).isTrue();
	}

	@Test
	@DisplayName("Отсутствующий показатель не становится нулём и учитывается отдельно от других показателей")
	void missingNutrientHasIndependentCoverage() {
		var partial = product(new NutritionValues(null, bd("10"), bd("0"), null));
		var totals = calculator.calculate(1, "Еда", List.of(row(0, partial, "100", false))).totals();
		assertThat(totals.energyKcal()).isNull();
		assertThat(totals.carbohydrateGrams()).isNull();
		assertThat(totals.proteinGrams()).isEqualByComparingTo("10");
		assertThat(totals.fatGrams()).isEqualByComparingTo("0");
		assertThat(totals.energyCovered()).isZero();
		assertThat(totals.fatCovered()).isOne();
		assertThat(totals.complete()).isFalse();
	}

	@Test
	@DisplayName("Неизвестный продукт или масса не учтены, известные нулевые значения учтены")
	void unknownIsNotAnExplicitZero() {
		var profile = product(new NutritionValues(bd("100"), bd("10"), bd("2"), bd("0")));
		var allUnknown = calculator.calculate(1, "Еда", List.of(
				new NutritionIngredient(0, "Первый", profile, ConfirmedMass.unknown()), row(1, null, "100", true))).totals();
		assertThat(allUnknown.energyKcal()).isNull();
		assertThat(allUnknown.energyCovered()).isZero();
		assertThat(allUnknown.complete()).isFalse();
		var zero = calculator.calculate(1, "Еда", List.of(row(0, profile, "0", false))).totals();
		assertThat(zero.energyKcal()).isEqualByComparingTo("0");
		assertThat(zero.energyCovered()).isOne();
		assertThat(zero.complete()).isTrue();
	}

	@Test
	@DisplayName("Порядок и полный перечень ингредиентов необходимы для интерпретации покрытия")
	void rejectsIncorrectIndicesAndEmptyInput() {
		assertThatThrownBy(() -> calculator.calculate(1, "Еда", List.of())).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> calculator.calculate(1, "Еда", List.of(row(1, null, "10", false))))
				.isInstanceOf(IllegalArgumentException.class);
	}

	private NutritionIngredient row(int index, NutritionProduct product, String grams, boolean approximate) {
		return new NutritionIngredient(index, "Продукт " + index, product, new ConfirmedMass(bd(grams), approximate));
	}
	private NutritionProduct product(NutritionValues values) {
		return new NutritionProduct("TEST", "Условный продукт", NutritionProduct.FoodState.RAW, values,
				new NutritionProduct.Source("Тест", "fixture", "https://example.org/food", "v1"));
	}
	private BigDecimal bd(String value) { return new BigDecimal(value); }
}
