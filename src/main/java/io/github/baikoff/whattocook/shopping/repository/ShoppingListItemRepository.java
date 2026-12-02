package io.github.baikoff.whattocook.shopping.repository;

import io.github.baikoff.whattocook.shopping.domain.ShoppingListItem;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ShoppingListItemRepository extends JpaRepository<ShoppingListItem, Long> {

	List<ShoppingListItem> findAllByOrderByPurchasedAscIdAsc();
}
