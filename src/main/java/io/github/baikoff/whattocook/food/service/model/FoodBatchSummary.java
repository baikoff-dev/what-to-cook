package io.github.baikoff.whattocook.food.service.model;

import java.time.Instant;

public record FoodBatchSummary(long id, String dish, Instant savedAt) {}
