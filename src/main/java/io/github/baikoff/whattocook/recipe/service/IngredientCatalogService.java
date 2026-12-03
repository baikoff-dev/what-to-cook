package io.github.baikoff.whattocook.recipe.service;

import io.github.baikoff.whattocook.recipe.domain.Ingredient;
import io.github.baikoff.whattocook.recipe.repository.IngredientRepository;

import java.util.Locale;
import java.util.UUID;

import org.springframework.stereotype.Service;

@Service
public class IngredientCatalogService {

	private final IngredientRepository ingredientRepository;

	public IngredientCatalogService(IngredientRepository ingredientRepository) {
		this.ingredientRepository = ingredientRepository;
	}

	public Ingredient findOrCreate(String ingredientName) {
		return ingredientRepository.findByNameRuIgnoreCase(ingredientName)
				.orElseGet(() -> ingredientRepository.save(new Ingredient(
						"USER_" + UUID.randomUUID().toString().replace("-", "").toUpperCase(Locale.ROOT),
						ingredientName)));
	}
}
