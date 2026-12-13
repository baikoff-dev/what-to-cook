package io.github.baikoff.whattocook.telegram.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import io.github.baikoff.whattocook.food.service.FoodBatchService;
import io.github.baikoff.whattocook.food.service.model.FoodBatchDetails;
import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import io.github.baikoff.whattocook.food.service.model.FoodDraftInput;
import io.github.baikoff.whattocook.nutrition.catalog.NutritionCatalog;
import io.github.baikoff.whattocook.nutrition.model.NutritionIngredient;
import io.github.baikoff.whattocook.nutrition.service.BatchNutritionService;
import io.github.baikoff.whattocook.nutrition.service.NutritionCalculator;
import io.github.baikoff.whattocook.telegram.model.TelegramButton;
import io.github.baikoff.whattocook.telegram.model.TelegramOutgoingMessage;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.core.io.DefaultResourceLoader;
import org.springframework.dao.DataAccessResourceFailureException;
import tools.jackson.databind.ObjectMapper;

class TelegramBatchNutritionServiceTest {
	private final FoodBatchService batches = mock(FoodBatchService.class);
	private final BatchNutritionService calculations = mock(BatchNutritionService.class);
	private final NutritionCalculator calculator = new NutritionCalculator();
	private final NutritionCatalog catalog = new NutritionCatalog(new DefaultResourceLoader(), new ObjectMapper(), "classpath:nutrition/calculation-products-v1.json");
	private final TelegramBatchNutritionService telegram = new TelegramBatchNutritionService(batches, calculations, catalog, calculator);
	private final FoodBatchDetails batch = new FoodBatchDetails(7, UUID.randomUUID(), 42, 42, Instant.now(),
			new FoodDraft("Еда", List.of(new FoodDraft.Ingredient("Рис", "стакан", List.of())), null, null, List.of()), FoodDraftInput.initial("Еда"));
	@BeforeEach
	void prepare() { when(batches.findById(42, 7)).thenReturn(Optional.of(batch)); }

	@Test
	@DisplayName("Не найденный продукт можно пропустить: результат частичный, значения неизвестны")
	void skipDoesNotInventValues() {
		telegram.handle(42, 42, "NUT_BEGIN:7");
		var missing = telegram.acceptText(42, 42, "неизвестный продукт");
		assertThat(missing.text()).contains("не найден");
		var preview = click(missing, "Нет подходящего продукта — пропустить");
		assertThat(preview.text()).contains("Частичный", "Энергия: неизвестно", "продукт не выбран");
		assertThat(preview.buttons()).allSatisfy(button -> assertThat(button.callbackData().getBytes(StandardCharsets.UTF_8).length).isLessThanOrEqualTo(64));
		verifyNoInteractions(calculations);
	}

	@Test
	@DisplayName("Некорректная масса не завершает шаг, старая кнопка выбора продукта не меняет текущий профиль")
	void invalidMassAndStaleSelectionAreSafe() {
		telegram.handle(42, 42, "NUT_BEGIN:7");
		var candidates = telegram.acceptText(42, 42, "рис");
		var mass = click(candidates, "Тестовый рис сухой · сухой");
		assertThat(mass.text()).contains("Тестовый справочник v1");
		assertThat(click(candidates, "Тестовый рис сухой · сухой").text()).contains("устарела");
		assertThat(telegram.acceptText(42, 42, "1 стакан").text()).contains("граммах", "не переводятся");
		var preview = telegram.acceptText(42, 42, "примерно 100 г");
		assertThat(preview.text()).contains("Полный", "приблизительный", "Энергия: 300 ккал");
	}

	@Test
	@DisplayName("Ошибка сохранения не теряет данные и ключ подтверждения, повтор использует тот же ключ")
	void saveRetryKeepsConfirmationAndSource() {
		var preview = preparePreview();
		when(calculations.save(eq(42L), eq(7L), any(UUID.class), anyList()))
				.thenThrow(new DataAccessResourceFailureException("секрет"))
				.thenReturn(new BatchNutritionService.SavedCalculation(1, UUID.randomUUID(), Instant.now(), null));
		var failed = click(preview, "Сохранить расчёт");
		assertThat(failed.text()).contains("Попробуй ещё раз").doesNotContain("секрет");
		assertThat(click(failed, "Сохранить расчёт").text()).contains("Расчёт сохранён");
		var confirmations = ArgumentCaptor.forClass(UUID.class);
		verify(calculations, org.mockito.Mockito.times(2)).save(eq(42L), eq(7L), confirmations.capture(), anyList());
		assertThat(confirmations.getAllValues().get(0)).isEqualTo(confirmations.getAllValues().get(1));
	}

	@Test
	@DisplayName("Отмена уничтожает черновик расчёта, старое сохранение не выполняется")
	void canceledSaveDoesNotReachDatabase() {
		var preview = preparePreview();
		telegram.cancel(42);
		assertThat(click(preview, "Сохранить расчёт").text()).contains("устарела");
		verifyNoInteractions(calculations);
	}

	@Test
	@DisplayName("Группа и чужой пользователь не видят личные продукты или расчёт")
	void privateActorGuardAndOwnerRead() {
		assertThat(telegram.handle(42, -100, "NUT_BEGIN:7").text()).contains("личном чате");
		assertThat(telegram.handle(42, -100, "NUT_VIEW:7").text()).contains("личном чате");
		assertThat(telegram.acceptText(42, -100, "100 г").text()).contains("личном чате");
		verifyNoInteractions(batches, calculations);
		when(batches.findById(43, 7)).thenReturn(Optional.empty());
		assertThat(telegram.handle(43, 43, "NUT_VIEW:7").text()).doesNotContain("Еда").contains("недоступна");
		verify(batches).findById(43, 7);
		verifyNoInteractions(calculations);
	}

	@Test
	@DisplayName("Редактирование массы делает старую кнопку сохранения недействительной")
	void editingInvalidatesOldSave() {
		var preview = preparePreview();
		click(preview, "Масса: Рис");
		var updated = telegram.acceptText(42, 42, "50 г");
		assertThat(updated.text()).contains("Энергия: 150 ккал");
		assertThat(click(preview, "Сохранить расчёт").text()).contains("устарела");
		verifyNoInteractions(calculations);
	}

	private TelegramOutgoingMessage preparePreview() {
		telegram.handle(42, 42, "NUT_BEGIN:7");
		click(telegram.acceptText(42, 42, "рис"), "Тестовый рис сухой · сухой");
		return telegram.acceptText(42, 42, "100 г");
	}
	private TelegramOutgoingMessage click(TelegramOutgoingMessage message, String label) {
		var button = message.buttons().stream().filter(item -> item.text().equals(label)).findFirst().orElseThrow();
		return telegram.handle(42, 42, button.callbackData());
	}
}
