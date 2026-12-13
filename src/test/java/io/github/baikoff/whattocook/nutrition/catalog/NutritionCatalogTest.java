package io.github.baikoff.whattocook.nutrition.catalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.core.io.ResourceLoader;
import tools.jackson.databind.ObjectMapper;

class NutritionCatalogTest {
	@Test
	@DisplayName("Рабочий справочник содержит проверенные профили USDA, не условные значения тестов")
	void productionCatalogContainsVerifiedSourceAndState() {
		var catalog = new NutritionCatalog(new DefaultResourceLoader(), new ObjectMapper(), "classpath:nutrition/products-v1.json");
		var rice = catalog.search("РИС белый").getFirst();
		assertThat(rice.code()).isEqualTo("USDA_168877");
		assertThat(rice.state().name()).isEqualTo("DRY");
		assertThat(rice.per100g().energyKcal()).isEqualByComparingTo("365");
		assertThat(rice.source().reference()).contains("FDC 168877");
		assertThat(rice.source().url()).isEqualTo("https://fdc.nal.usda.gov/food-details/168877/nutrients");
		assertThat(catalog.search("свекла")).hasSize(1);
		assertThat(catalog.search("неизвестный продукт")).isEmpty();
		assertThat(catalog.search(" ")).isEmpty();
	}

	@Test
	@DisplayName("Разные экземпляры приложения независимо загружают разные версии справочника")
	void noGlobalCacheAcrossRestarts() {
		var first = new NutritionCatalog(new DefaultResourceLoader(), new ObjectMapper(), "classpath:nutrition/calculation-products-v1.json");
		var second = new NutritionCatalog(new DefaultResourceLoader(), new ObjectMapper(), "classpath:nutrition/calculation-products-v2.json");
		assertThat(first.search("рис").getFirst().per100g().energyKcal()).isEqualByComparingTo("300");
		assertThat(second.search("рис").getFirst().per100g().energyKcal()).isEqualByComparingTo("250");
	}

	@Test
	@DisplayName("Справочник не загружается по HTTP; испорченные данные и дубликаты кодов отклоняются")
	void rejectsRemoteAndInvalidCatalog() {
		var loader = mock(ResourceLoader.class);
		var validProduct = """
				{"code":"TEST","nameRu":"Тест","state":"RAW",
				 "per100g":{"energyKcal":10},
				 "source":{"name":"Тест","reference":"test","url":"https://example.org/test","version":"v1"}}
				""";
		for (var content : new String[] {
				"{\"schemaVersion\":2,\"datasetVersion\":\"v1\",\"products\":[" + validProduct + "]}",
				"{\"schemaVersion\":1,\"datasetVersion\":\"v1\",\"products\":[" + validProduct + "," + validProduct + "]}",
				"{\"schemaVersion\":1,\"datasetVersion\":\"v1\",\"products\":[" + validProduct.replace(":10", ":-10") + "]}",
				"{broken json}"}) {
			when(loader.getResource("classpath:test.json")).thenReturn(new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)));
			assertThatThrownBy(() -> new NutritionCatalog(loader, new ObjectMapper(), "classpath:test.json")).isInstanceOf(RuntimeException.class);
		}
		assertThatThrownBy(() -> new NutritionCatalog(loader, new ObjectMapper(), "https://example.org/test.json"))
				.isInstanceOf(IllegalArgumentException.class);
	}
}
