package io.github.baikoff.whattocook.test.acceptance.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.util.ClassUtils;

import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

class LegacyMvcRemovalAcceptanceTest extends AbstractIntegrationTest {

	@Test
	void backendExposesRestApiWithoutLegacyHtmlInterface() throws IOException, InterruptedException {
		assertThat(get("/api/recipes").statusCode())
				.as("REST API каталога должно оставаться доступным")
				.isEqualTo(200);

		for (var legacyPath : List.of(
				"/",
				"/recipes",
				"/assistant",
				"/preferences/pantry",
				"/preferences/restrictions")) {
			assertThat(get(legacyPath).statusCode())
					.as("устаревший HTML-маршрут %s должен отсутствовать", legacyPath)
					.isEqualTo(404);
		}

		assertThat(ClassUtils.isPresent(
				"org.thymeleaf.TemplateEngine",
				getClass().getClassLoader()))
				.as("Thymeleaf не должен присутствовать в backend")
				.isFalse();
	}
}
