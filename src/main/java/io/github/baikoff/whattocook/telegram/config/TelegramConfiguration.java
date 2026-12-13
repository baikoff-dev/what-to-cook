package io.github.baikoff.whattocook.telegram.config;

import io.github.baikoff.whattocook.assistant.service.DishRecommendationService;
import io.github.baikoff.whattocook.food.service.FoodDraftParser;
import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.nutrition.catalog.NutritionCatalog;
import io.github.baikoff.whattocook.nutrition.service.BatchNutritionService;
import io.github.baikoff.whattocook.nutrition.service.NutritionCalculator;
import io.github.baikoff.whattocook.telegram.service.TelegramBatchNutritionService;
import io.github.baikoff.whattocook.image.storage.RecipeImageContentReader;
import io.github.baikoff.whattocook.shopping.service.ShoppingListService;
import io.github.baikoff.whattocook.telegram.client.TelegramBotApiClient;
import io.github.baikoff.whattocook.telegram.polling.TelegramLongPollingRunner;
import io.github.baikoff.whattocook.telegram.service.TelegramFoodDraftService;
import io.github.baikoff.whattocook.telegram.service.TelegramFoodBatchService;
import io.github.baikoff.whattocook.telegram.service.TelegramRecommendationService;
import io.github.baikoff.whattocook.telegram.service.TelegramShoppingListService;
import io.github.baikoff.whattocook.telegram.service.TelegramUpdateHandler;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.telegram", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(TelegramProperties.class)
public class TelegramConfiguration {

	@Bean
	TelegramBotApiClient telegramBotApiClient(
			TelegramProperties properties,
			ObjectMapper objectMapper) {
		return new TelegramBotApiClient(properties, objectMapper);
	}

	@Bean
	TelegramRecommendationService telegramRecommendationService(
			DishRecommendationService recommendationService,
			RecipeImageContentReader imageContentReader) {
		return new TelegramRecommendationService(recommendationService, imageContentReader);
	}

	@Bean
	TelegramShoppingListService telegramShoppingListService(
			ShoppingListService shoppingListService) {
		return new TelegramShoppingListService(shoppingListService);
	}

	@Bean
	@ConditionalOnProperty(prefix = "app.food-assistant", name = "enabled", havingValue = "true")
	TelegramFoodDraftService telegramFoodDraftService(FoodDraftParser parser, TelegramBotApiClient client, FoodBatchService batches) {
		return new TelegramFoodDraftService(parser, client::sendMessage, batches);
	}

	@Bean
	@ConditionalOnProperty(prefix = "app.food-assistant", name = "enabled", havingValue = "true")
	TelegramFoodBatchService telegramFoodBatchService(FoodBatchService batches, BatchNutritionService nutrition) {
		return new TelegramFoodBatchService(batches, nutrition);
	}

	@Bean
	@ConditionalOnProperty(prefix = "app.food-assistant", name = "enabled", havingValue = "true")
	TelegramBatchNutritionService telegramBatchNutritionService(FoodBatchService batches, BatchNutritionService nutrition,
			NutritionCatalog catalog, NutritionCalculator calculator) {
		return new TelegramBatchNutritionService(batches, nutrition, catalog, calculator);
	}

	@Bean
	TelegramUpdateHandler telegramUpdateHandler(
			TelegramProperties properties,
			TelegramRecommendationService recommendationService,
			TelegramShoppingListService shoppingListService,
			ObjectProvider<TelegramFoodDraftService> foodDraftService,
			ObjectProvider<TelegramFoodBatchService> foodBatchService,
			ObjectProvider<TelegramBatchNutritionService> nutritionService) {
		return new TelegramUpdateHandler(
				properties.getAllowedUserIds(),
				recommendationService,
				shoppingListService,
				foodDraftService.getIfAvailable(), foodBatchService.getIfAvailable(), nutritionService.getIfAvailable());
	}

	@Bean
	TelegramLongPollingRunner telegramLongPollingRunner(
			TelegramBotApiClient client,
			TelegramUpdateHandler updateHandler) {
		return new TelegramLongPollingRunner(client, updateHandler);
	}
}
