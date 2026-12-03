package io.github.baikoff.whattocook.telegram.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;

import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;
import io.github.baikoff.whattocook.shopping.service.ShoppingListItemNotFoundException;
import io.github.baikoff.whattocook.shopping.service.ShoppingListService;
import io.github.baikoff.whattocook.shopping.service.model.ShoppingListEntry;

import java.math.BigDecimal;
import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class TelegramShoppingListServiceTest {
	private final ShoppingListService shopping = mock(ShoppingListService.class);
	private final TelegramShoppingListService telegram = new TelegramShoppingListService(shopping);

	@Test
	@DisplayName("Пустой список предлагает ручное добавление продукта")
	void emptyListOffersManualAddition() {
		when(shopping.getList()).thenReturn(List.of());
		assertThat(telegram.show(42).buttons())
				.anyMatch(button -> button.callbackData().equals("SHOPPING_ADD"));
	}

	@Test
	@DisplayName("Название, количество с запятой и единица сохраняются через общий сервис один раз")
	void manualDialogSavesOnce() {
		var amount = new BigDecimal("1.5");
		when(shopping.addManualItem("Молоко", amount, MeasurementUnit.LITER)).thenReturn(List.of(
				new ShoppingListEntry(1L, "Молоко", amount, MeasurementUnit.LITER, false)));
		telegram.beginManualItem(42);
		assertThat(telegram.acceptManualInput(42, "  Молоко  ").text()).contains("Сколько нужно");
		var units = telegram.acceptManualInput(42, "1,5");
		assertThat(units.buttons()).hasSize(MeasurementUnit.values().length + 1);
		assertThat(units.buttons()).anyMatch(button -> button.callbackData().equals("SHOPPING_UNIT:LITER"));

		assertThat(telegram.selectManualUnit(42, "SHOPPING_UNIT:LITER").text())
				.contains("Продукт добавлен", "Молоко — 1.5 л");
		assertThat(telegram.awaitsManualInput(42)).isFalse();
		assertThat(telegram.selectManualUnit(42, "SHOPPING_UNIT:LITER").text()).contains("больше не активна");
		verify(shopping, times(1)).addManualItem("Молоко", amount, MeasurementUnit.LITER);
	}

	@ParameterizedTest
	@ValueSource(strings = {"0", "-1", "1.0001", "1e3", "10000000", "много", " "})
	@DisplayName("Неверное количество не сохраняется и позволяет повторить ввод")
	void invalidAmountCanBeCorrected(String input) {
		telegram.beginManualItem(42);
		telegram.acceptManualInput(42, "Молоко");
		assertThat(telegram.acceptManualInput(42, input).text()).contains("количество больше нуля");
		assertThat(telegram.selectManualUnit(42, "SHOPPING_UNIT:LITER").text()).contains("больше не активна");
		assertThat(telegram.acceptManualInput(42, "2").text()).contains("Выбери единицу");
		verifyNoInteractions(shopping);
	}

	@Test
	@DisplayName("Пустое и длинное название отклоняются до ввода количества")
	void invalidNameCanBeCorrected() {
		telegram.beginManualItem(42);
		assertThat(telegram.acceptManualInput(42, " ").text()).contains("от 1 до 150");
		assertThat(telegram.acceptManualInput(42, "я".repeat(151)).text()).contains("от 1 до 150");
		assertThat(telegram.acceptManualInput(42, "Хлеб").text()).contains("Сколько нужно: Хлеб");
		verifyNoInteractions(shopping);
	}

	@Test
	@DisplayName("Отмена удаляет черновик только текущего чата")
	void cancelIsIsolatedByChat() {
		telegram.beginManualItem(42);
		telegram.beginManualItem(43);
		telegram.cancelManualItem(42);
		assertThat(telegram.awaitsManualInput(42)).isFalse();
		assertThat(telegram.awaitsManualInput(43)).isTrue();
		telegram.selectManualUnit(42, "SHOPPING_UNIT:PIECE");
		verifyNoInteractions(shopping);
	}

	@Test
	@DisplayName("Ошибка общего сервиса возвращает к исправлению количества без потери названия")
	void amountOverflowCanBeCorrected() {
		when(shopping.addManualItem("Молоко", new BigDecimal("9999999"), MeasurementUnit.LITER))
				.thenThrow(new IllegalArgumentException("Количество позиции в списке покупок слишком велико"));
		telegram.beginManualItem(42);
		telegram.acceptManualInput(42, "Молоко");
		telegram.acceptManualInput(42, "9999999");
		assertThat(telegram.selectManualUnit(42, "SHOPPING_UNIT:LITER").text())
				.contains("слишком велико", "Введи другое количество");
		assertThat(telegram.acceptManualInput(42, "1").text()).contains("Молоко — 1", "Выбери единицу");
	}

	@Test
	@DisplayName("Текст вместо кнопки и неизвестная единица повторяют выбор без сохранения")
	void unitChoiceRequiresValidButton() {
		telegram.beginManualItem(42);
		telegram.acceptManualInput(42, "Хлеб");
		telegram.acceptManualInput(42, "2");
		assertThat(telegram.acceptManualInput(42, "штуки").text()).contains("Выбери единицу");
		assertThat(telegram.selectManualUnit(42, "SHOPPING_UNIT:UNKNOWN").text()).contains("Выбери единицу");
		verifyNoInteractions(shopping);
	}

	@Test
	@DisplayName("Позиция удалена между чтением и нажатием — старое сообщение обновляется")
	void deletionDuringToggleRefreshesMessage() {
		var shopping = mock(ShoppingListService.class);
		var item = new ShoppingListEntry(1L, "Картофель", BigDecimal.ONE, MeasurementUnit.KILOGRAM, false);
		when(shopping.getList()).thenReturn(List.of(item), List.of());
		when(shopping.updatePurchased(1, true)).thenThrow(new ShoppingListItemNotFoundException(1));

		var message = new TelegramShoppingListService(shopping).toggle(42, 38, "SHOPPING_TOGGLE:1");

		assertThat(message.editMessageId()).isEqualTo(38L);
		assertThat(message.text()).contains("Список покупок пока пуст");
		assertThat(message.buttons()).noneMatch(button -> button.callbackData().startsWith("SHOPPING_TOGGLE:"));
	}
}
