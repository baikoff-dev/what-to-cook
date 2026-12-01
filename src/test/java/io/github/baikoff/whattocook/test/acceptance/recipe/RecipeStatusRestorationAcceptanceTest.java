package io.github.baikoff.whattocook.test.acceptance.recipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import io.github.baikoff.whattocook.recipe.domain.RecipeStatus;
import io.github.baikoff.whattocook.recipe.repository.RecipeRepository;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

class RecipeStatusRestorationAcceptanceTest extends AbstractIntegrationTest {

	@Autowired
	private RecipeRepository recipeRepository;

	@Test
	@DisplayName("После восстановления из архива рецепт сохраняет прежний статус")
	void restoredRecipeKeepsItsPreviousStatus() throws IOException, InterruptedException {
		var form = validRecipeForm();
		form.setNameRu("Рецепт для восстановления статуса");
		form.setStatus(RecipeStatus.TESTED);
		var recipeId = recipeManagementService.create(form);

		try {
			var archiveResponse = send("PUT", "/api/recipes/" + recipeId + "/archive");
			var restoreResponse = send("DELETE", "/api/recipes/" + recipeId + "/archive");
			var detailsResponse = get("/api/recipes/" + recipeId);

			assertThat(archiveResponse.statusCode()).isEqualTo(200);
			assertThat(archiveResponse.body()).isEqualTo("{\"archived\":true}");
			assertThat(restoreResponse.statusCode()).isEqualTo(200);
			assertThat(restoreResponse.body()).isEqualTo("{\"archived\":false}");
			assertThat(detailsResponse.statusCode()).isEqualTo(200);
			assertThat(detailsResponse.body())
					.contains("\"status\":\"Проверен\"");
		} finally {
			recipeRepository.deleteById(recipeId);
		}
	}

	private HttpResponse<String> send(String method, String path) throws IOException, InterruptedException {
		var request = HttpRequest.newBuilder()
				.uri(URI.create("http://127.0.0.1:" + port + path))
				.method(method, HttpRequest.BodyPublishers.noBody())
				.build();
		return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
	}
}
