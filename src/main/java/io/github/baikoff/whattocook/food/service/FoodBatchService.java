package io.github.baikoff.whattocook.food.service;

import io.github.baikoff.whattocook.food.repository.FoodBatchRepository;
import io.github.baikoff.whattocook.food.service.model.FoodBatchDetails;
import io.github.baikoff.whattocook.food.service.model.FoodBatchPage;
import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import io.github.baikoff.whattocook.food.service.model.FoodDraftInput;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;

@Service
public class FoodBatchService {
	private static final int PAGE_SIZE = 10;
	private final FoodBatchRepository repository;
	private final ObjectMapper mapper;

	public FoodBatchService(FoodBatchRepository repository, ObjectMapper mapper) {
		this.repository = repository;
		this.mapper = mapper;
	}

	@Transactional(timeout = 5)
	public FoodBatchDetails save(long userId, long chatId, UUID confirmationId, FoodDraft draft, FoodDraftInput source) {
		requireUser(userId);
		Objects.requireNonNull(confirmationId);
		Objects.requireNonNull(source);
		Objects.requireNonNull(draft);
		if (draft.dish() == null || draft.dish().isBlank() || draft.dish().length() > 150
				|| draft.ingredients().isEmpty() || draft.ingredients().size() > 50) {
			throw new IllegalArgumentException("Некорректный снимок состава партии");
		}
		var draftJson = mapper.writeValueAsString(draft);
		var sourceJson = mapper.writeValueAsString(source);
		if (draftJson.length() > 100_000 || sourceJson.length() > 100_000) {
			throw new IllegalArgumentException("Снимок партии слишком большой");
		}
		repository.insertIfAbsent(confirmationId, userId, chatId, draft.dish(), draftJson, sourceJson, Instant.now());
		return repository.findByConfirmation(userId, confirmationId).map(this::details)
				.orElseThrow(() -> new IllegalStateException("Подтверждение партии недоступно"));
	}

	@Transactional(readOnly = true)
	public Optional<FoodBatchDetails> findByConfirmation(long userId, UUID confirmationId) {
		requireUser(userId);
		return repository.findByConfirmation(userId, confirmationId).map(this::details);
	}

	@Transactional(readOnly = true)
	public Optional<FoodBatchDetails> findById(long userId, long id) {
		requireUser(userId);
		return id > 0 ? repository.findById(userId, id).map(this::details) : Optional.empty();
	}

	@Transactional(readOnly = true)
	public FoodBatchPage list(long userId, Long beforeId) {
		requireUser(userId);
		if (beforeId != null && beforeId <= 0) throw new IllegalArgumentException("Некорректная страница партий");
		var rows = repository.list(userId, beforeId, PAGE_SIZE + 1);
		var visible = rows.stream().limit(PAGE_SIZE).toList();
		return new FoodBatchPage(visible, rows.size() > PAGE_SIZE ? visible.getLast().id() : null);
	}

	private FoodBatchDetails details(FoodBatchRepository.StoredBatch row) {
		return new FoodBatchDetails(row.id(), row.confirmationId(), row.userId(), row.chatId(), row.savedAt(),
				mapper.readValue(row.draftJson(), FoodDraft.class), mapper.readValue(row.sourceJson(), FoodDraftInput.class));
	}

	private void requireUser(long userId) {
		if (userId <= 0) throw new IllegalArgumentException("Некорректный Telegram ID владельца партии");
	}
}
