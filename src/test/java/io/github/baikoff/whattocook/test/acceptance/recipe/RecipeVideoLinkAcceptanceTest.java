package io.github.baikoff.whattocook.test.acceptance.recipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import io.github.baikoff.whattocook.recipe.repository.RecipeRepository;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

class RecipeVideoLinkAcceptanceTest extends AbstractIntegrationTest {

	private static final String VIDEO_URL = "https://video.example/recipes/test-soup";

	@Autowired
	private RecipeRepository recipeRepository;

	@Test
	@DisplayName("После создания рецепта ссылка на видео отображается в его карточке")
	void createdRecipeShowsVideoLink() throws IOException, InterruptedException {
		Long createdRecipeId = null;

		try {
			var form = validRecipeForm();
			form.setNameRu("Тестовый суп с видео");
			form.setVideoUrl(VIDEO_URL);
			createdRecipeId = recipeManagementService.create(form);

			var detailsResponse = get("/api/recipes/" + createdRecipeId);

			assertThat(detailsResponse.statusCode()).isEqualTo(200);
			assertThat(detailsResponse.body())
					.contains("\"videoUrl\":\"" + VIDEO_URL + "\"");
		} finally {
			if (createdRecipeId != null && recipeRepository.existsById(createdRecipeId)) {
				recipeRepository.deleteById(createdRecipeId);
			}
		}
	}

}
