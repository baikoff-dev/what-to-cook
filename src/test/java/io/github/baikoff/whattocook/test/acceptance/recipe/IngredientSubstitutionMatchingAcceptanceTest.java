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

import io.github.baikoff.whattocook.pantry.service.PantryService;
import io.github.baikoff.whattocook.restriction.domain.RestrictionMode;
import io.github.baikoff.whattocook.test.support.AbstractIntegrationTest;
import tools.jackson.databind.ObjectMapper;

class IngredientSubstitutionMatchingAcceptanceTest extends AbstractIntegrationTest {

    private static final String RECIPE_NAME = "Помидоры с яйцом по-китайски";

    @Autowired
    private PantryService pantryService;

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

    @Test
    @DisplayName("Подбор по продуктам не предлагает замену с ограничением EXCLUDE")
    void matchingDoesNotOfferExcludedSubstitute() throws IOException, InterruptedException {
        assertExcludedSubstituteIsNotOffered(false, false);
    }

    @Test
    @DisplayName("Помощник не предлагает замену с ограничением EXCLUDE")
    void assistantDoesNotOfferExcludedSubstitute() throws IOException, InterruptedException {
        assertExcludedSubstituteIsNotOffered(true, false);
    }

    @Test
    @DisplayName("Подбор не использует исключённую замену из кладовой")
    void matchingDoesNotOfferExcludedPantrySubstitute() throws IOException, InterruptedException {
        assertExcludedSubstituteIsNotOffered(false, true);
    }

    @Test
    @DisplayName("Помощник не использует исключённую замену из кладовой")
    void assistantDoesNotOfferExcludedPantrySubstitute() throws IOException, InterruptedException {
        assertExcludedSubstituteIsNotOffered(true, true);
    }

    private void assertExcludedSubstituteIsNotOffered(boolean assistant, boolean fromPantry)
            throws IOException, InterruptedException {
        var drySherryId = ingredientIds("Сухой херес").getFirst();
        var selectedProductIds = ingredientIds(
                "Куриное яйцо", "Помидор", "Зелёный лук", "Белый перец", "Кунжутное масло", "Сахар");
        var previousRule = recipeRestrictionService.getRules().stream()
                .filter(rule -> rule.ingredientId().equals(drySherryId))
                .findFirst();
        var previousPantryIds = pantryService.getIngredientIds();
        try {
            recipeRestrictionService.save(restrictionForm(
                    drySherryId, RestrictionMode.EXCLUDE, "Исключить продукт из замен"));
            if (fromPantry) {
                var pantryIds = new java.util.ArrayList<>(previousPantryIds);
                pantryIds.add(drySherryId);
                pantryService.save(pantryIds);
            }

            var selectedIds = new java.util.ArrayList<>(selectedProductIds);
            if (!fromPantry) {
                selectedIds.add(drySherryId);
            }
            var queryIds = selectedIds.stream()
                    .map(String::valueOf).collect(java.util.stream.Collectors.joining(","));
            var response = assistant
                    ? requestAssistant(selectedIds.toArray(Long[]::new))
                    : get("/api/recipe-matches?ingredientIds=" + queryIds);

            assertThat(response.statusCode()).isEqualTo(200);
            var body = new ObjectMapper().readTree(response.body());
            var recipes = assistant ? body.path("items") : body.path("recipes");
            var recipe = recipes.valueStream()
                    .filter(item -> item.path("nameRu").asText().equals(RECIPE_NAME))
                    .findFirst();
            assertThat(recipe)
                    .as("Рецепт должен оставаться доступен благодаря выбранным продуктам")
                    .isPresent();
            assertThat(recipe.orElseThrow().path("substitutionUsages").valueStream()
                    .map(item -> item.path("substituteIngredientName").asText()).toList())
                    .as("Запрещённый херес не должен предлагаться вместо шаосинского вина")
                    .doesNotContain("Сухой херес");
            assertThat(recipe.orElseThrow().path("missingIngredients").valueStream()
                    .map(item -> item.asText()).toList())
                    .contains("Шаосинское вино");
        } finally {
            if (fromPantry) {
                pantryService.save(java.util.List.copyOf(previousPantryIds));
            }
            recipeRestrictionService.delete(drySherryId);
            previousRule.ifPresent(rule -> recipeRestrictionService.save(restrictionForm(
                    drySherryId, rule.mode(), rule.note())));
        }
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

    private HttpResponse<String> requestAssistant(Long... ingredientIds)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder()
                .uri(URI.create("http://127.0.0.1:" + port + "/api/assistant/recommendations"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(
                        "{\"mode\":\"PREFERENCES\",\"ingredientIds\":" + java.util.List.of(ingredientIds)
                                + ",\"goal\":\"USE_PRODUCTS\"}"))
                .build();
        return HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
    }
}
