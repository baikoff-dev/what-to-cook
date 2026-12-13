package io.github.baikoff.whattocook.nutrition.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class GramMassParserTest {
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {"100 г|100|false", "примерно 200 г|200|true", "около 0,2 кг|200|true",
			"≈ 1.5 кг|1500|true", "0 граммов|0|false", " 1.125 г |1.125|false", "2 килограмма|2000|false"})
	@DisplayName("Подтверждённая масса имеет явную единицу и отдельную отметку приблизительности")
	void explicitGramsOrKilograms(String text, String grams, boolean approximate) {
		var mass = GramMassParser.parse(text);
		assertThat(mass.grams()).isEqualByComparingTo(grams);
		assertThat(mass.approximate()).isEqualTo(approximate);
	}

	@ParameterizedTest
	@ValueSource(strings = {"не знаю", "Неизвестно", "пропустить"})
	@DisplayName("Неизвестное не заменяется нулём")
	void unknown(String text) {
		assertThat(GramMassParser.parse(text).grams()).isNull();
		assertThat(GramMassParser.parse(text).approximate()).isFalse();
	}

	@ParameterizedTest
	@ValueSource(strings = {"100", "1 ложка", "200 мл", "6 картофелин", "-10 г", "1e3 г", "NaN г", "10-20 г", "1000001 г", "1.0001 г", "100 г и 50 г", ""})
	@DisplayName("Штуки, объём, диапазон и некорректные числа не превращаются в граммы")
	void rejectsUnsupportedQuantities(String text) {
		assertThatThrownBy(() -> GramMassParser.parse(text)).isInstanceOf(IllegalArgumentException.class);
	}
}
