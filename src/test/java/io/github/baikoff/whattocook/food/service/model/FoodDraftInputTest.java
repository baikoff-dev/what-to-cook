package io.github.baikoff.whattocook.food.service.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class FoodDraftInputTest {
	@Test
	@DisplayName("Первое описание передаётся без изменения пробелов и переносов")
	void initialDescriptionIsUnchanged() {
		assertThat(FoodDraftInput.initial("  Суп\nс фасолью ").sourceText()).isEqualTo("  Суп\nс фасолью ");
	}

	@Test
	@DisplayName("Уточнения добавляются по порядку, не меняя предыдущий контекст")
	void clarificationHistoryIsImmutableAndOrdered() {
		var first = FoodDraftInput.initial("Примерно 1.5 кг мяса");
		var second = first.clarify("Соус — паста");
		var third = second.clarify("Пасты две ложки");
		assertThat(first.clarifications()).isEmpty();
		assertThat(second.clarifications()).containsExactly("Соус — паста");
		assertThat(third.clarifications()).containsExactly("Соус — паста", "Пасты две ложки");
		assertThat(third.sourceText()).contains("Примерно 1.5 кг мяса", "Уточнение пользователя 1:\nСоус — паста",
				"Уточнение пользователя 2:\nПасты две ложки");
	}

	@Test
	@DisplayName("Внешний изменяемый список не может менять уже собранный контекст")
	void inputDefensivelyCopiesClarifications() {
		var texts = new ArrayList<>(List.of("Без масла"));
		var input = new FoodDraftInput("Овощи", texts);
		texts.clear();
		assertThat(input.clarifications()).containsExactly("Без масла");
		assertThatThrownBy(() -> input.clarifications().add("Другое")).isInstanceOf(UnsupportedOperationException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "\n"})
	@DisplayName("Пустые описание и уточнение не становятся контекстом")
	void rejectsBlankText(String text) {
		assertThatThrownBy(() -> FoodDraftInput.initial(text)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> FoodDraftInput.initial("Суп").clarify(text)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	@DisplayName("Лимит учитывает весь контекст и служебные разделители, история не обрезается")
	void totalLimitDoesNotSilentlyTruncateHistory() {
		var input = FoodDraftInput.initial("я".repeat(8000));
		assertThat(input.sourceText()).hasSize(8000);
		assertThatThrownBy(() -> input.clarify("Без масла")).isInstanceOf(IllegalArgumentException.class);
		assertThat(input.clarifications()).isEmpty();
	}
}
