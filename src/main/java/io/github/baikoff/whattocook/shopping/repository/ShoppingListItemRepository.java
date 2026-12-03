package io.github.baikoff.whattocook.shopping.repository;

import io.github.baikoff.whattocook.shopping.domain.ShoppingListItem;

import java.util.List;
import java.util.Optional;

import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ShoppingListItemRepository extends JpaRepository<ShoppingListItem, Long> {

	// Один общий список защищается на всю транзакцию, включая создание первой позиции.
	@Query(value = """
			SELECT 1 FROM pg_advisory_xact_lock(
				hashtext('what-to-cook'), hashtext('shopping_list_items'))
			""", nativeQuery = true)
	Integer lockForMutation();

	List<ShoppingListItem> findAllByOrderByPurchasedAscIdAsc();

	Optional<ShoppingListItem> findByIngredient_IdAndUnitAndPurchased(
			Long ingredientId,
			MeasurementUnit unit,
			boolean purchased);
}
