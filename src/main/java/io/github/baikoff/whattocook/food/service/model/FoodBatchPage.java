package io.github.baikoff.whattocook.food.service.model;

import java.util.List;

public record FoodBatchPage(List<FoodBatchSummary> batches, Long nextBeforeId) {
	public FoodBatchPage { batches = List.copyOf(batches); }
}
