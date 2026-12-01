package io.github.baikoff.whattocook.test.acceptance.recipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;

class IngredientSubstitutionMatchingAcceptanceTest extends AbstractIntegrationTest {

    private static final String RECIPE_NAME = "Помидоры с яйцом по-китайски";
    @Test
    @DisplayName("Подбор по продуктам учитывает допустимую замену ингредиента")
    void matchingPageCountsAllowedSubstitution() throws IOException, InterruptedException {
        var drySherryId = ingredientIds("Сухой херес").getFirst();

        var response = get("/api/recipe-matches?ingredientIds=" + drySherryId);

        assertThat(response.statusCode()).isEqualTo(200);
        assertSubstitutionMatch(response.body());
    }

    @Test
    @DisplayName("Помощник учитывает допустимую замену ингредиента")
    void assistantCountsAllowedSubstitution() throws IOException, InterruptedException {
        var drySherryId = ingredientIds("Сухой херес").getFirst();

        var response = requestAssistant(drySherryId);

        assertThat(response.statusCode()).isEqualTo(200);
        assertSubstitutionMatch(response.body());
    }

    private void assertSubstitutionMatch(String responseBody) {
        assertThat(responseBody)
                .contains(RECIPE_NAME)
                .contains("\"matchPercentage\":40")
                .contains("\"matchedIngredientCount\":4")
                .contains("\"requiredIngredientCount\":10")
                .contains("\"originalIngredientName\":\"Шаосинское вино\"")
                .contains("\"substituteIngredientName\":\"Сухой херес\"");
    }

    private HttpResponse<String> requestAssistant(long ingredientId)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/assistant/recommendations"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"mode\":\"PREFERENCES\",\"ingredientIds\":[" + ingredientId
                                + "],\"goal\":\"USE_PRODUCTS\"}"))
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
