package io.github.baikoff.whattocook.nutrition.service;

import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.nutrition.model.NutritionIngredient;
import io.github.baikoff.whattocook.nutrition.model.NutritionSnapshot;
import io.github.baikoff.whattocook.nutrition.repository.BatchNutritionRepository;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class BatchNutritionService {
	private final FoodBatchService batches;
	private final BatchNutritionRepository repository;
	private final NutritionCalculator calculator;
	private final ObjectMapper mapper;
	public BatchNutritionService(FoodBatchService batches, BatchNutritionRepository repository,
			NutritionCalculator calculator, ObjectMapper mapper) {
		this.batches = batches;
		this.repository = repository;
		this.calculator = calculator;
		this.mapper = mapper;
	}

	@Transactional(timeout = 5)
	public SavedCalculation save(long userId, long batchId, UUID confirmation, List<NutritionIngredient> ingredients) {
		Objects.requireNonNull(confirmation);
		var batch = batches.findById(userId, batchId).orElseThrow(() -> new IllegalArgumentException("Партия недоступна"));
		var existing = repository.findByConfirmation(userId, batchId, confirmation);
		if (existing.isPresent()) return details(existing.orElseThrow());
		var original = batch.draft().ingredients();
		if (ingredients.size() != original.size()) throw new IllegalArgumentException("Состав расчёта не соответствует партии");
		for (int i = 0; i < original.size(); i++) {
			if (ingredients.get(i).index() != i || !Objects.equals(ingredients.get(i).name(), original.get(i).name())) {
				throw new IllegalArgumentException("Ингредиенты расчёта не соответствуют партии");
			}
		}
		var snapshot = calculator.calculate(batchId, batch.draft().dish(), ingredients);
		var json = mapper.writeValueAsString(snapshot);
		if (json.length() > 200_000) throw new IllegalArgumentException("Снимок расчёта слишком большой");
		repository.insertIfAbsent(userId, batchId, confirmation, json, Instant.now());
		return repository.findByConfirmation(userId, batchId, confirmation).map(this::details)
				.orElseThrow(() -> new IllegalStateException("Подтверждение расчёта недоступно"));
	}

	@Transactional(readOnly = true)
	public Optional<SavedCalculation> latest(long userId, long batchId) {
		if (userId <= 0) throw new IllegalArgumentException("Некорректный владелец расчёта");
		return batchId > 0 ? repository.latest(userId, batchId).map(this::details) : Optional.empty();
	}

	private SavedCalculation details(BatchNutritionRepository.StoredCalculation value) {
		var snapshot = mapper.readValue(value.json(), NutritionSnapshot.class);
		if (snapshot.algorithmVersion() != 1 || snapshot.batchId() != value.batchId()) {
			throw new IllegalStateException("Неподдерживаемая версия расчёта");
		}
		return new SavedCalculation(value.id(), value.confirmationId(), value.savedAt(), snapshot);
	}

	public record SavedCalculation(long id, UUID confirmationId, Instant savedAt, NutritionSnapshot snapshot) {}
}
