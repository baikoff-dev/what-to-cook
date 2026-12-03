package io.github.baikoff.whattocook.shopping.domain;

import io.github.baikoff.whattocook.recipe.domain.Ingredient;
import io.github.baikoff.whattocook.recipe.domain.MeasurementUnit;

import java.math.BigDecimal;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;

@Entity
@Table(
		name = "shopping_list_items",
		uniqueConstraints = @UniqueConstraint(
				name = "uq_shopping_list_items_product_unit_state",
				columnNames = {"ingredient_id", "unit", "purchased"}))
public class ShoppingListItem {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "ingredient_id", nullable = false)
	private Ingredient ingredient;

	@Column(name = "ingredient_name", nullable = false, length = 150)
	private String ingredientName;

	@Column(nullable = false, precision = 10, scale = 3)
	private BigDecimal amount;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30)
	private MeasurementUnit unit;

	@Column(nullable = false)
	private boolean purchased;

	protected ShoppingListItem() {
	}

	public ShoppingListItem(Ingredient ingredient, BigDecimal amount, MeasurementUnit unit) {
		var quantity = ShoppingQuantity.normalize(amount, unit);
		this.ingredient = ingredient;
		this.ingredientName = ingredient.getNameRu();
		this.amount = quantity.amount();
		this.unit = quantity.unit();
		this.purchased = false;
	}

	public Long getId() {
		return id;
	}

	public Long getIngredientId() {
		return ingredient.getId();
	}

	public String getIngredientName() {
		return ingredientName;
	}

	public BigDecimal getAmount() {
		return amount;
	}

	public MeasurementUnit getUnit() {
		return unit;
	}

	public boolean isPurchased() {
		return purchased;
	}

	public void changePurchased(boolean purchased) {
		this.purchased = purchased;
	}

	public void addAmount(BigDecimal additionalAmount) {
		if (additionalAmount == null || additionalAmount.signum() <= 0) {
			throw new IllegalArgumentException("Добавляемое количество должно быть больше нуля");
		}
		this.amount = this.amount.add(additionalAmount);
	}
}
