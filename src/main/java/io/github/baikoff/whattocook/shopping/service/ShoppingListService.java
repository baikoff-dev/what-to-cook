package io.github.baikoff.whattocook.shopping.service;

import io.github.baikoff.whattocook.pantry.service.PantryService;
import io.github.baikoff.whattocook.recipe.domain.RecipeStatus;
import io.github.baikoff.whattocook.recipe.repository.RecipeRepository;
import io.github.baikoff.whattocook.recipe.service.RecipeNotFoundException;
import io.github.baikoff.whattocook.recipe.service.RecipePortionCalculator;
import io.github.baikoff.whattocook.shopping.domain.ShoppingListItem;
import io.github.baikoff.whattocook.shopping.repository.ShoppingListItemRepository;
import io.github.baikoff.whattocook.shopping.service.model.ShoppingListEntry;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ShoppingListService {

	private final ShoppingListItemRepository shoppingListItemRepository;
	private final RecipeRepository recipeRepository;
	private final PantryService pantryService;
	private final RecipePortionCalculator portionCalculator;

	public ShoppingListService(
			ShoppingListItemRepository shoppingListItemRepository,
			RecipeRepository recipeRepository,
			PantryService pantryService,
			RecipePortionCalculator portionCalculator) {
		this.shoppingListItemRepository = shoppingListItemRepository;
		this.recipeRepository = recipeRepository;
		this.pantryService = pantryService;
		this.portionCalculator = portionCalculator;
	}

	@Transactional
	public List<ShoppingListEntry> addRecipe(long recipeId, Integer requestedServings) {
		var recipe = recipeRepository.findByIdAndStatusNot(recipeId, RecipeStatus.ARCHIVED)
				.orElseThrow(() -> new RecipeNotFoundException(recipeId));
		var servings = portionCalculator.resolveServings(requestedServings, recipe.getServings());
		var pantryIngredientIds = pantryService.getIngredientIds();

		var newItems = recipe.getIngredients().stream()
				.filter(ingredient -> !ingredient.isOptional())
				.filter(ingredient -> !pantryIngredientIds.contains(ingredient.getIngredient().getId()))
				.map(ingredient -> new ShoppingListItem(
						ingredient.getIngredient(),
						portionCalculator.recalculate(
								ingredient.getAmount(),
								recipe.getServings(),
								servings),
						ingredient.getUnit()))
				.toList();

		shoppingListItemRepository.saveAll(newItems);
		return getList();
	}

	@Transactional(readOnly = true)
	public List<ShoppingListEntry> getList() {
		return shoppingListItemRepository.findAllByOrderByPurchasedAscIdAsc().stream()
				.map(item -> new ShoppingListEntry(
						item.getId(),
						item.getIngredientName(),
						item.getAmount(),
						item.getUnit(),
						item.isPurchased()))
				.toList();
	}

	@Transactional
	public List<ShoppingListEntry> updatePurchased(long itemId, boolean purchased) {
		var item = getItem(itemId);
		item.changePurchased(purchased);
		shoppingListItemRepository.save(item);
		return getList();
	}

	@Transactional
	public void deleteItem(long itemId) {
		shoppingListItemRepository.delete(getItem(itemId));
	}

	@Transactional
	public void clear() {
		shoppingListItemRepository.deleteAllInBatch();
	}

	private ShoppingListItem getItem(long itemId) {
		return shoppingListItemRepository.findById(itemId)
				.orElseThrow(() -> new ShoppingListItemNotFoundException(itemId));
	}
}
