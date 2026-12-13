package io.github.baikoff.whattocook.product.translation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.ObjectMapper;

class OllamaProductTranslatorTest {
	private final ObjectMapper mapper = new ObjectMapper();
	private final ProductTranslationProperties properties = new ProductTranslationProperties(
			"http://127.0.0.1:11434", "test-model", 2, 10, Duration.ofSeconds(5));
	private final List<ProductTranslation.Input> input = List.of(
			new ProductTranslation.Input(7, 11, "Milk, 3.2% fat", "Dairy Products"));

	@Test void retainsNumbersAndAllowsRussianDecimalComma() {
		try (var client = new OllamaProductTranslator(properties, mapper)) {
			var result = client.validate(mapper.valueToTree(Map.of("products", List.of(Map.of(
					"id", 7, "nameRu", "Молоко 3,2% жирности", "categoryRu", "Молочные продукты", "aliases", List.of("молоко"))))), input);
			assertThat(result).containsExactly(new ProductTranslation(7, "Молоко 3,2% жирности", "Молочные продукты", List.of("молоко")));
		}
	}
	@ParameterizedTest
	@ValueSource(strings = {
			"{\"products\":[]}",
			"{\"products\":[{\"id\":8,\"nameRu\":\"Молоко 3.2%\",\"categoryRu\":\"Молочные продукты\",\"aliases\":[]}]}",
			"{\"products\":[{\"id\":\"7\",\"nameRu\":\"Молоко 3.2%\",\"categoryRu\":\"Молочные продукты\",\"aliases\":[]}]}",
			"{\"products\":[{\"id\":7,\"nameRu\":\"Молоко 2%\",\"categoryRu\":\"Молочные продукты\",\"aliases\":[]}]}",
			"{\"products\":[{\"id\":7,\"nameRu\":\"Milk 3.2%\",\"categoryRu\":\"Молочные продукты\",\"aliases\":[]}]}",
			"{\"products\":[{\"id\":7,\"nameRu\":\"Молоко 3.2%\",\"categoryRu\":null,\"aliases\":[]}]}",
			"{\"products\":[{\"id\":7,\"nameRu\":\"Молоко 3.2%\",\"categoryRu\":\"Молочные продукты\",\"aliases\":[\"milk\"]}]}"
	})
	void rejectsIncompleteMismatchedOrNonRussianTranslations(String json) {
		try (var client = new OllamaProductTranslator(properties, mapper)) {
			assertThatThrownBy(() -> client.validate(mapper.readTree(json), input)).isInstanceOf(IllegalArgumentException.class);
		}
	}
	@Test void rejectsDuplicateIdsEvenWhenCountMatches() {
		var two = List.of(input.getFirst(), new ProductTranslation.Input(8, 12, "Milk, 3.2% fat", "Dairy Products"));
		var item = Map.of("id", 7, "nameRu", "Молоко 3.2%", "categoryRu", "Молочные продукты", "aliases", List.of());
		try (var client = new OllamaProductTranslator(properties, mapper)) {
			assertThatThrownBy(() -> client.validate(mapper.valueToTree(Map.of("products", List.of(item, item))), two))
					.isInstanceOf(IllegalArgumentException.class);
		}
	}
	@ParameterizedTest @ValueSource(strings = {"https://example.org", "http://user:password@localhost", "http://localhost/?token=secret"})
	void neverSendsDescriptionsToExternalServersOrUrlsWithCredentials(String url) {
		assertThatThrownBy(() -> new ProductTranslationProperties(url, "model", 2, 10, Duration.ofSeconds(5)))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
