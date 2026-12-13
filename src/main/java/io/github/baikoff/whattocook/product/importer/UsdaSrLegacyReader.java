package io.github.baikoff.whattocook.product.importer;

import io.github.baikoff.whattocook.nutrition.model.NutritionValues;
import io.github.baikoff.whattocook.product.domain.ImportedProduct;
import java.io.InputStream;
import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.springframework.stereotype.Component;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

@Component
public class UsdaSrLegacyReader {
	private static final Map<Integer, String> UNITS = Map.of(1008, "kcal", 1003, "g", 1004, "g", 1005, "g");
	private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("M/d/uuuu").withResolverStyle(ResolverStyle.STRICT);
	private final ObjectMapper mapper;
	private final ObjectReader recordReader;
	public UsdaSrLegacyReader(ObjectMapper mapper) {
		this.mapper = mapper;
		// Следующая запись массива — не лишние данные после отдельного продукта.
		// Корень и отсутствие лишнего текста после всего файла проверяются ниже.
		this.recordReader = mapper.readerFor(JsonNode.class).without(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
	}

	public int read(InputStream input, Consumer<ImportedProduct> consumer) {
		try (var parser = mapper.createParser(input)) {
			if (parser.nextToken() != JsonToken.START_OBJECT) throw invalid();
			boolean found = false;
			int count = 0;
			var ids = new HashSet<String>();
			while (parser.nextToken() != JsonToken.END_OBJECT) {
				if (parser.currentToken() == null) throw invalid();
				var field = parser.currentName();
				var valueToken = parser.nextToken();
				if (!"SRLegacyFoods".equals(field)) { parser.skipChildren(); continue; }
				if (found || valueToken != JsonToken.START_ARRAY) throw invalid();
				found = true;
				while (parser.nextToken() != JsonToken.END_ARRAY) {
					if (parser.currentToken() != JsonToken.START_OBJECT) throw invalid();
					if (++count > 1_000_000) throw new IllegalArgumentException("В файле слишком много записей");
					var product = product(recordReader.readValue(parser));
					if (!ids.add(product.externalId())) throw new IllegalArgumentException("FDC ID повторяется внутри файла: " + product.externalId());
					consumer.accept(product);
				}
			}
			if (!found || count == 0 || parser.nextToken() != null) throw invalid();
			return count;
		}
	}

	private ImportedProduct product(JsonNode food) {
		if (!"SR Legacy".equals(food.path("dataType").asString()) || !food.path("fdcId").isIntegralNumber()) throw invalid();
		long id = food.path("fdcId").bigIntegerValue().longValueExact();
		String externalId = Long.toString(id);
		var name = text(food.path("description"), true);
		var category = text(food.path("foodCategory").path("description"), false);
		var publication = text(food.path("publicationDate"), false);
		LocalDate date = publication == null ? null : publication.contains("/")
				? LocalDate.parse(publication, DATE) : LocalDate.parse(publication);
		if (!food.path("foodNutrients").isArray() || food.path("foodNutrients").size() > 1000) throw invalid();
		var values = new HashMap<Integer, BigDecimal>();
		for (var item : food.path("foodNutrients")) {
			var nutrient = item.path("nutrient");
			if (!nutrient.path("id").isIntegralNumber()) throw invalid();
			int nutrientId = nutrient.path("id").bigIntegerValue().intValueExact();
			if (!UNITS.containsKey(nutrientId)) continue;
			if (!UNITS.get(nutrientId).equalsIgnoreCase(nutrient.path("unitName").asString()) || values.containsKey(nutrientId)) {
				throw new IllegalArgumentException("Неверная единица или повтор показателя у FDC " + externalId);
			}
			var amount = item.path("amount");
			if (!amount.isMissingNode() && !amount.isNull() && !amount.isNumber()) throw invalid();
			values.put(nutrientId, amount.isNumber() ? amount.decimalValue() : null);
		}
		var nutrients = new NutritionValues(values.get(1008), values.get(1003), values.get(1004), values.get(1005));
		var canonical = List.of(externalId, name, category == null ? "" : category, date == null ? "" : date.toString(),
				number(nutrients.energyKcal()), number(nutrients.proteinGrams()), number(nutrients.fatGrams()), number(nutrients.carbohydrateGrams()));
		var hash = HexFormat.of().formatHex(sha256().digest(mapper.writeValueAsBytes(canonical)));
		return new ImportedProduct(externalId, name, category, date, nutrients, hash);
	}

	private String text(JsonNode node, boolean required) {
		if (node.isMissingNode() || node.isNull()) {
			if (required) throw invalid();
			return null;
		}
		if (!node.isString() || node.asString().isBlank()) throw invalid();
		return node.asString();
	}
	private String number(BigDecimal number) { return number == null ? "?" : number.stripTrailingZeros().toPlainString(); }
	public static MessageDigest sha256() {
		try { return MessageDigest.getInstance("SHA-256"); }
		catch (NoSuchAlgorithmException exception) { throw new IllegalStateException("SHA-256 недоступен", exception); }
	}
	private IllegalArgumentException invalid() { return new IllegalArgumentException("Ожидается непустая выгрузка USDA SR Legacy JSON с корректными полями"); }
}
