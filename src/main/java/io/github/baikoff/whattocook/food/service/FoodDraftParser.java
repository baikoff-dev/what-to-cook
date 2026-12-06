package io.github.baikoff.whattocook.food.service;

import io.github.baikoff.whattocook.food.service.model.FoodDraft;

public interface FoodDraftParser {
	FoodDraft parse(String description);
}
