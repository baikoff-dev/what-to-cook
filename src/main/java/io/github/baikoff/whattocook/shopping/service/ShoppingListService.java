package io.github.baikoff.whattocook.shopping.service;

import io.github.baikoff.whattocook.pantry.service.PantryService;
import io.github.baikoff.whattocook.recipe.domain.RecipeStatus;
import io.github.baikoff.whattocook.recipe.domain.Ingredient;
import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;
import io.github.baikoff.whattocook.recipe.repository.RecipeRepository;
import io.github.baikoff.whattocook.recipe.service.IngredientCatalogService;
import io.github.baikoff.whattocook.recipe.service.RecipeNotFoundException;
import io.github.baikoff.whattocook.recipe.service.RecipePortionCalculator;
import io.github.baikoff.whattocook.shopping.domain.ShoppingListItem;
import io.github.baikoff.whattocook.shopping.domain.ShoppingQuantity;
import io.github.baikoff.whattocook.shopping.repository.ShoppingListItemRepository;
import io.github.baikoff.whattocook.shopping.service.model.ShoppingListEntry;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShoppingListService {

	private static final BigDecimal MAX_STORED_AMOUNT = new BigDecimal("9999999.999");

	private final ShoppingListItemRepository shoppingListItemRepository;
	private final RecipeRepository recipeRepository;
	private final IngredientCatalogService ingredientCatalogService;
	private final PantryService pantryService;
	private final RecipePortionCalculator portionCalculator;

	public ShoppingListService(
			ShoppingListItemRepository shoppingListItemRepository,
			RecipeRepository recipeRepository,
			IngredientCatalogService ingredientCatalogService,
			PantryService pantryService,
			RecipePortionCalculator portionCalculator) {
		this.shoppingListItemRepository = shoppingListItemRepository;
		this.recipeRepository = recipeRepository;
		this.ingredientCatalogService = ingredientCatalogService;
		this.pantryService = pantryService;
		this.portionCalculator = portionCalculator;
	}

	@Transactional
	public List<ShoppingListEntry> addRecipe(long recipeId, Integer requestedServings) {
		shoppingListItemRepository.lockForMutation();
		var recipe = recipeRepository.findByIdAndStatusNot(recipeId, RecipeStatus.ARCHIVED)
				.orElseThrow(() -> new RecipeNotFoundException(recipeId));
		var servings = portionCalculator.resolveServings(requestedServings, recipe.getServings());
		var pantryIngredientIds = pantryService.getIngredientIds();

		recipe.getIngredients().stream()
				.filter(ingredient -> !ingredient.isOptional())
				.filter(ingredient -> !pantryIngredientIds.contains(ingredient.getIngredient().getId()))
				.forEach(ingredient -> addIngredient(
						ingredient.getIngredient(),
						ShoppingQuantity.normalize(
								portionCalculator.recalculate(
										ingredient.getAmount(),
										recipe.getServings(),
										servings),
								ingredient.getUnit())));
		return getList();
	}

	@Transactional
	public List<ShoppingListEntry> addManualItem(String ingredientName, BigDecimal amount, MeasurementUnit unit) {
		if (ingredientName == null || ingredientName.isBlank() || ingredientName.strip().length() > 150) {
			throw new IllegalArgumentException("Укажи название продукта длиной до 150 символов");
		}
		if (amount == null || amount.signum() <= 0 || amount.stripTrailingZeros().scale() > 3) {
			throw new IllegalArgumentException("Укажи количество больше нуля с точностью до трёх знаков после запятой");
		}
		if (unit == null) {
			throw new IllegalArgumentException("Выбери единицу измерения");
		}
		var quantity = ShoppingQuantity.normalize(amount, unit);
		shoppingListItemRepository.lockForMutation();
		var ingredient = ingredientCatalogService.findOrCreate(ingredientName.strip());
		addIngredient(ingredient, quantity);
		return getList();
	}

	@Transactional(readOnly = true)
	public List<ShoppingListEntry> getList() {
		return shoppingListItemRepository.findAllByOrderByPurchasedAscIdAsc().stream()
				.map(this::toEntry)
				.toList();
	}

	@Transactional
	public List<ShoppingListEntry> updatePurchased(long itemId, boolean purchased) {
		shoppingListItemRepository.lockForMutation();
		var item = getItem(itemId);
		if (item.isPurchased() == purchased) {
			return getList();
		}

		var targetItem = shoppingListItemRepository.findByIngredient_IdAndUnitAndPurchased(
				item.getIngredientId(),
				item.getUnit(),
				purchased);
		if (targetItem.isPresent()) {
			checkAmountLimit(targetItem.get().getAmount().add(item.getAmount()));
			targetItem.get().addAmount(item.getAmount());
			shoppingListItemRepository.delete(item);
		} else {
			item.changePurchased(purchased);
		}
		return getList();
	}

	@Transactional
	public void deleteItem(long itemId) {
		shoppingListItemRepository.lockForMutation();
		shoppingListItemRepository.delete(getItem(itemId));
	}

	@Transactional
	public void clear() {
		shoppingListItemRepository.lockForMutation();
		shoppingListItemRepository.deleteAllInBatch();
	}

	private ShoppingListItem getItem(long itemId) {
		return shoppingListItemRepository.findById(itemId)
				.orElseThrow(() -> new ShoppingListItemNotFoundException(itemId));
	}

	private void addIngredient(Ingredient ingredient, ShoppingQuantity quantity) {
		checkAmountLimit(quantity.amount());
		var existingItem = shoppingListItemRepository.findByIngredient_IdAndUnitAndPurchased(
				ingredient.getId(),
				quantity.unit(),
				false);
		if (existingItem.isPresent()) {
			checkAmountLimit(existingItem.get().getAmount().add(quantity.amount()));
			existingItem.get().addAmount(quantity.amount());
		} else {
			shoppingListItemRepository.save(
					new ShoppingListItem(ingredient, quantity.amount(), quantity.unit()));
		}
	}

	private void checkAmountLimit(BigDecimal amount) {
		if (amount.compareTo(MAX_STORED_AMOUNT) > 0) {
			throw new IllegalArgumentException("Количество позиции в списке покупок слишком велико");
		}
	}

	private ShoppingListEntry toEntry(ShoppingListItem item) {
		var displayQuantity = ShoppingQuantity.normalized(
				item.getAmount(),
				item.getUnit()).forDisplay();
		return new ShoppingListEntry(
				item.getId(),
				item.getIngredientName(),
				displayQuantity.amount(),
				displayQuantity.unit(),
				item.isPurchased());
	}
}
