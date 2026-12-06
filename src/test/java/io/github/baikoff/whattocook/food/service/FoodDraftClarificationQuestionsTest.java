package io.github.baikoff.whattocook.food.service;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.baikoff.whattocook.food.service.model.FoodDraft;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class FoodDraftClarificationQuestionsTest {
	private final FoodDraftClarificationQuestions questions = new FoodDraftClarificationQuestions();

	@Test
	@DisplayName("Подсказки берут неизвестные продукты и обжаривание из черновика, не привязаны к борщу")
	void usesDraftDataInsteadOfSpecificDishNames() {
		var draft = new FoodDraft("Рис", List.of(
				new FoodDraft.Ingredient("Сливки", null, List.of()),
				new FoodDraft.Ingredient("Грибы", null, List.of())), null, null,
				List.of("Лук обжарен, масло не уточнено"));
		assertThat(questions.questions(draft)).hasSize(3).satisfies(items -> {
			assertThat(items.get(0)).contains("Сливки", "сколько");
			assertThat(items.get(1)).contains("Грибы", "сколько");
			assertThat(items.get(2)).contains("Лук", "масло");
		});
	}

	@Test
	@DisplayName("Явное обжаривание без масла не порождает вопрос о неуточнённом масле")
	void doesNotAskAboutOilWhenAbsenceIsExplicit() {
		var draft = new FoodDraft("Овощи", List.of(), null, new BigDecimal("2"), List.of("Свёкла обжарена без масла"));
		assertThat(questions.questions(draft)).isEmpty();
	}

	@Test
	@DisplayName("Подсказок не больше трёх даже при большом числе неизвестных продуктов")
	void questionsAreBounded() {
		var ingredients = java.util.stream.IntStream.range(0, 50)
				.mapToObj(i -> new FoodDraft.Ingredient("Продукт " + i, null, List.of())).toList();
		assertThat(questions.questions(new FoodDraft("Суп", ingredients, null, null, List.of()))).hasSize(3);
	}

	@Test
	@DisplayName("Сомнения и неизвестный выход становятся вопросами, а не утверждениями")
	void asksAboutUncertaintyAndUnknownYield() {
		var draft = new FoodDraft("Мясо", List.of(new FoodDraft.Ingredient("Свинина", "1 кг", List.of("Вроде корейка"))),
				new BigDecimal("5"), null, List.of());
		assertThat(questions.questions(draft)).hasSize(2).satisfies(items -> {
			assertThat(items.get(0)).contains("Вроде корейка");
			assertThat(items.get(1)).contains("не выход блюда");
		});
	}
}
