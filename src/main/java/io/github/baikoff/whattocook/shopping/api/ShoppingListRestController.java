package io.github.baikoff.whattocook.shopping.api;

import io.github.baikoff.whattocook.shopping.service.ShoppingListService;

import java.net.URI;

import jakarta.validation.Valid;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/shopping-list")
public class ShoppingListRestController {

	private final ShoppingListService shoppingListService;

	public ShoppingListRestController(ShoppingListService shoppingListService) {
		this.shoppingListService = shoppingListService;
	}

	@GetMapping
	public ShoppingListResponse getList() {
		return ShoppingListResponse.from(shoppingListService.getList());
	}

	@PostMapping("/recipes/{recipeId}")
	public ResponseEntity<ShoppingListResponse> addRecipe(
			@PathVariable long recipeId,
			@Valid @RequestBody AddRecipeToShoppingListRequest request) {
		var response = ShoppingListResponse.from(
				shoppingListService.addRecipe(recipeId, request.servings()));
		return ResponseEntity.created(URI.create("/api/shopping-list")).body(response);
	}

	@PostMapping("/items")
	public ResponseEntity<ShoppingListResponse> addItem(
			@Valid @RequestBody AddShoppingListItemRequest request) {
		var response = ShoppingListResponse.from(shoppingListService.addManualItem(
				request.ingredientName(), request.amount(), request.unit()));
		return ResponseEntity.created(URI.create("/api/shopping-list")).body(response);
	}

	@PutMapping("/items/{itemId}")
	public ShoppingListResponse updateItem(
			@PathVariable long itemId,
			@Valid @RequestBody UpdateShoppingListItemRequest request) {
		return ShoppingListResponse.from(
				shoppingListService.updatePurchased(itemId, request.purchased()));
	}

	@DeleteMapping("/items/{itemId}")
	public ResponseEntity<Void> deleteItem(@PathVariable long itemId) {
		shoppingListService.deleteItem(itemId);
		return ResponseEntity.noContent().build();
	}

	@DeleteMapping
	public ResponseEntity<Void> clear() {
		shoppingListService.clear();
		return ResponseEntity.noContent().build();
	}
}
