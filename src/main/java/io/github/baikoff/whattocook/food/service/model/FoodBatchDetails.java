package io.github.baikoff.whattocook.food.service.model;

import java.time.Instant;
import java.util.UUID;

public record FoodBatchDetails(long id, UUID confirmationId, long telegramUserId, long telegramChatId,
		Instant savedAt, FoodDraft draft, FoodDraftInput source) {}
