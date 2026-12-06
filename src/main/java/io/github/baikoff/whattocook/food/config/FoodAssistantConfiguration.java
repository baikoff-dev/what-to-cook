package io.github.baikoff.whattocook.food.config;

import io.github.baikoff.whattocook.food.client.OllamaFoodDraftClient;
import io.github.baikoff.whattocook.food.service.FoodDraftParser;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.ObjectMapper;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(prefix = "app.food-assistant", name = "enabled", havingValue = "true")
@EnableConfigurationProperties(FoodAssistantProperties.class)
public class FoodAssistantConfiguration {
	@Bean
	FoodDraftParser foodDraftParser(FoodAssistantProperties properties, ObjectMapper mapper) {
		return new OllamaFoodDraftClient(properties, mapper);
	}
}
