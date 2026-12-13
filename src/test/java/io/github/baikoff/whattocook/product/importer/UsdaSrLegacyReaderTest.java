package io.github.baikoff.whattocook.product.importer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.baikoff.whattocook.product.domain.ImportedProduct;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class UsdaSrLegacyReaderTest {
	private final UsdaSrLegacyReader reader = new UsdaSrLegacyReader(new ObjectMapper());
	private static final String FOOD = """
			{"fdcId":90000001,"dataType":"SR Legacy","description":"Тестовый рис, raw",
			 "publicationDate":"4/1/2019","foodCategory":{"description":"Тестовая категория"},
			 "foodNutrients":[{"nutrient":{"id":1008,"unitName":"kcal"},"amount":300},
			 {"nutrient":{"id":1003,"unitName":"g"},"amount":10},
			 {"nutrient":{"id":1004,"unitName":"g"},"amount":0},
			 {"nutrient":{"id":1062,"unitName":"kJ"},"amount":9999}]}
			""";

	@Test
	@DisplayName("Записи читаются последовательно, значения в кДж не заменяют ккал, неизвестное не становится нулём")
	void streamsProductsWithSourceAndNullableNutrients() {
		var products = read(dataset(FOOD + "," + FOOD.replace("90000001", "90000002")));
		assertThat(products).hasSize(2);
		var first = products.getFirst();
		assertThat(first.originalName()).isEqualTo("Тестовый рис, raw");
		assertThat(first.publicationDate().toString()).isEqualTo("2019-04-01");
		assertThat(first.per100g().energyKcal()).isEqualByComparingTo("300");
		assertThat(first.per100g().fatGrams()).isEqualByComparingTo("0");
		assertThat(first.per100g().carbohydrateGrams()).isNull();
		assertThat(first.contentHash()).hasSize(64);
	}

	@Test
	@DisplayName("Канонический отпечаток не зависит от записи одинаковых десятичных чисел")
	void fingerprintUsesDecimalValueNotScale() {
		assertThat(read(dataset(FOOD)).getFirst().contentHash())
				.isEqualTo(read(dataset(FOOD.replace("\"amount\":300", "\"amount\":300.000"))).getFirst().contentHash());
	}

	@ParameterizedTest
	@ValueSource(strings = {"{}", "[]", "{\"SRLegacyFoods\":[]}", "{\"SRLegacyFoods\":{}}", "{\"SRLegacyFoods\":[null]}",
			"{\"SRLegacyFoods\":[", "{\"SRLegacyFoods\":[] ,\"SRLegacyFoods\":[]}"})
	@DisplayName("Неизвестный, пустой, повторный или обрезанный корень отклоняется")
	void rejectsInvalidRoot(String json) { assertThatThrownBy(() -> read(json)).isInstanceOf(RuntimeException.class); }

	@Test
	@DisplayName("После всего файла нельзя добавлять второй JSON-документ")
	void rejectsTrailingContent() {
		assertThatThrownBy(() -> read(dataset(FOOD) + "{}" )).isInstanceOf(RuntimeException.class);
	}

	@Test
	@DisplayName("Повтор ID внутри выгрузки не скрывается как успешная идемпотентность")
	void rejectsDuplicateProductId() {
		assertThatThrownBy(() -> read(dataset(FOOD + "," + FOOD))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("повторяется");
	}

	@ParameterizedTest
	@ValueSource(strings = {"wrong-unit", "wrong-type", "negative", "string-number", "duplicate-nutrient", "bad-date"})
	@DisplayName("Проверяются тип выгрузки, единицы, числа, даты и уникальность показателей")
	void rejectsMalformedValues(String error) {
		var food = switch (error) {
			case "wrong-unit" -> FOOD.replace("\"kcal\"", "\"g\"");
			case "wrong-type" -> FOOD.replace("SR Legacy", "Branded");
			case "negative" -> FOOD.replace("\"amount\":300", "\"amount\":-1");
			case "string-number" -> FOOD.replace("\"amount\":300", "\"amount\":\"300\"");
			case "bad-date" -> FOOD.replace("4/1/2019", "2/31/2019");
			default -> FOOD.replace("\"id\":1062,\"unitName\":\"kJ\"", "\"id\":1008,\"unitName\":\"kcal\"");
		};
		assertThatThrownBy(() -> read(dataset(food))).isInstanceOf(RuntimeException.class);
	}
	private String dataset(String foods) { return "{\"SRLegacyFoods\":[" + foods + "]}"; }
	private ArrayList<ImportedProduct> read(String json) {
		var products = new ArrayList<ImportedProduct>();
		reader.read(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)), products::add);
		return products;
	}
}
