package io.github.baikoff.whattocook.product.translation;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import tools.jackson.databind.ObjectMapper;

/** Ручная проверка установленной Ollama, без доступа к рабочей базе и без публикации переводов. */
@EnabledIfSystemProperty(named = "product.translation.probe", matches = "true")
class ProductTranslationModelProbeTest {
	@Test void translatesDiverseDescriptionsForHumanReview() throws Exception {
		var mapper = new ObjectMapper();
		var inputs = List.of(
				new ProductTranslation.Input(1366, 1366, "Rice, white, long-grain, regular, raw, enriched", "Cereal Grains and Pasta"),
				new ProductTranslation.Input(1367, 1367, "Rice, white, long-grain, regular, enriched, cooked", "Cereal Grains and Pasta"),
				new ProductTranslation.Input(1634, 1634, "Beets, raw", "Vegetables and Vegetable Products"),
				new ProductTranslation.Input(2726, 2726, "Beef, loin, tenderloin steak, boneless, separable lean and fat, trimmed to 0\" fat, all grades, cooked, grilled", "Beef Products"),
				new ProductTranslation.Input(90001, 1, "Milk, reduced fat, fluid, 2% milkfat, with added vitamin A and vitamin D", "Dairy and Egg Products"),
				new ProductTranslation.Input(90002, 2, "Chicken, broilers or fryers, breast, meat only, raw", "Poultry Products"),
				new ProductTranslation.Input(90003, 3, "Cereals ready-to-eat, KELLOGG, KELLOGG'S CORN FLAKES", "Breakfast Cereals"),
				new ProductTranslation.Input(2196, 2196, "Rice, white, long-grain, parboiled, enriched, dry", "Cereal Grains and Pasta"));
		if (Boolean.getBoolean("product.translation.probe.from-catalog")) {
			try (var http = HttpClient.newHttpClient()) {
				var request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:8080/api/products?size=8")).timeout(Duration.ofSeconds(10)).GET().build();
				var response = http.send(request, HttpResponse.BodyHandlers.ofString());
				assertThat(response.statusCode()).isEqualTo(200);
				inputs = mapper.readTree(response.body()).path("items").valueStream().map(item ->
						new ProductTranslation.Input(item.path("id").asLong(), item.path("id").asLong(),
								item.path("originalName").asString(), item.has("originalCategory")
										? item.path("originalCategory").asString() : item.path("category").asString())).toList();
			}
		}
		var settings = new ProductTranslationProperties("http://127.0.0.1:11434", "qwen3.5:9b-q4_K_M", 8, 8, Duration.ofMinutes(5));
		long start = System.nanoTime();
		try (var client = new OllamaProductTranslator(settings, mapper)) {
			var response = client.request(inputs);
			// В ручном probe сохраняется только ответ на публичные названия для разбора ошибки.
			Files.writeString(Path.of("target/product-translation-probe-response.json"), response);
			var result = client.readResponse(response, inputs);
			long milliseconds = Duration.ofNanos(System.nanoTime() - start).toMillis();
			var report = Path.of("target/product-translation-probe.json");
			Files.writeString(report, mapper.writerWithDefaultPrettyPrinter().writeValueAsString(
					Map.of("model", settings.model(), "elapsedMilliseconds", milliseconds, "input", inputs, "translations", result)));
			assertThat(result).hasSameSizeAs(inputs);
			System.out.println("Пробный перевод: " + inputs.size() + " продуктов, " + milliseconds + " мс. Отчёт: " + report);
		}
	}
}
