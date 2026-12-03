package io.github.baikoff.whattocook.restriction.service;

import io.github.baikoff.whattocook.restriction.domain.RestrictionMode;

import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public record RestrictionPolicy(Map<Long, RestrictionRule> rules) {

	public RestrictionPolicy {
		rules = Map.copyOf(rules);
	}

	public Set<Long> excludedIngredientIds() {
		return rules.entrySet().stream()
				.filter(entry -> entry.getValue().mode() == RestrictionMode.EXCLUDE)
				.map(Map.Entry::getKey)
				.collect(Collectors.toUnmodifiableSet());
	}

	public record RestrictionRule(RestrictionMode mode, String note) {
	}
}
