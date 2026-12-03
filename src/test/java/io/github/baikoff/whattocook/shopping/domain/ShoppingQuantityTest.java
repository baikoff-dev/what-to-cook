package io.github.baikoff.whattocook.shopping.domain;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;

import java.math.BigDecimal;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ShoppingQuantityTest {

	@Test
	@DisplayName("Масса хранится в граммах и показывается в удобной единице")
	void normalizesAndDisplaysWeight() {
		var quantity = ShoppingQuantity.normalize(new BigDecimal("1.700"), MeasurementUnit.KILOGRAM);

		assertThat(quantity.amount()).isEqualByComparingTo("1700");
		assertThat(quantity.unit()).isEqualTo(MeasurementUnit.GRAM);
		assertThat(quantity.forDisplay().amount()).isEqualByComparingTo("1.7");
		assertThat(quantity.forDisplay().unit()).isEqualTo(MeasurementUnit.KILOGRAM);
	}

	@Test
	@DisplayName("Объём хранится в миллилитрах и показывается в удобной единице")
	void normalizesAndDisplaysVolume() {
		var quantity = ShoppingQuantity.normalize(new BigDecimal("1.5"), MeasurementUnit.LITER);

		assertThat(quantity.amount()).isEqualByComparingTo("1500");
		assertThat(quantity.unit()).isEqualTo(MeasurementUnit.MILLILITER);
		assertThat(quantity.forDisplay().amount()).isEqualByComparingTo("1.5");
		assertThat(quantity.forDisplay().unit()).isEqualTo(MeasurementUnit.LITER);
	}

	@Test
	@DisplayName("Кулинарные единицы не преобразуются без точного правила")
	void keepsNonConvertibleCookingUnits() {
		var quantity = ShoppingQuantity.normalize(new BigDecimal("3"), MeasurementUnit.TABLESPOON);

		assertThat(quantity.amount()).isEqualByComparingTo("3");
		assertThat(quantity.unit()).isEqualTo(MeasurementUnit.TABLESPOON);
		assertThat(quantity.forDisplay()).isEqualTo(quantity);
	}
}
