package io.github.baikoff.whattocook.product.curated;

import java.util.ArrayList;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class CuratedProductSetRepository {
	private final JdbcTemplate jdbc;
	public CuratedProductSetRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

	public Result apply(CuratedProductSet set) {
		// Те же ключи, что у импорта исходника и машинного перевода. Не ждём длительную генерацию.
		for (long key : new long[] {6041202, 6041203}) {
			if (!Boolean.TRUE.equals(jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(?)", Boolean.class, key))) {
				throw conflict("Импорт или перевод продуктов уже выполняется. Повтори применение набора позже");
			}
		}
		var previous = jdbc.queryForList("SELECT file_hash FROM nutrition_translation_catalogs WHERE version = ?", String.class, set.version());
		if (!previous.isEmpty() && !previous.getFirst().equals(set.fileHash())) throw conflict("Содержимое русского набора изменилось: укажи новую версию");
		var targets = new ArrayList<Target>();
		for (var entry : set.products()) {
			var matches = jdbc.query("""
					SELECT r.id, r.original_name, r.category, r.source_version
					FROM nutrition_products p JOIN nutrition_product_revisions r ON r.id = p.current_revision_id
					WHERE p.source_code = ? AND p.dataset = ? AND p.external_id = ? FOR UPDATE OF p, r
					""", (row, index) -> new Target(row.getLong("id"), row.getString("original_name"), row.getString("category"), row.getString("source_version"), entry),
					set.source().code(), set.source().dataset(), entry.externalId());
			if (matches.size() != 1) throw conflict("Продукт из русского набора отсутствует в источнике: " + entry.externalId());
			var target = matches.getFirst();
			if (!target.name().equals(entry.originalName()) || !Objects.equals(target.category(), entry.originalCategory())
					|| !target.version().equals(set.source().version())) {
				throw conflict("Исходное описание или версия продукта изменились: " + entry.externalId() + ". Набор не применён");
			}
			targets.add(target);
		}
		jdbc.update("INSERT INTO nutrition_translation_catalogs (version, file_hash, entry_count) VALUES (?, ?, ?) ON CONFLICT (version) DO NOTHING",
				set.version(), set.fileHash(), set.products().size());
		int applied = 0;
		for (var target : targets) {
			var entry = target.entry();
			applied += jdbc.update("""
					INSERT INTO nutrition_product_translations (revision_id, name_ru, category_ru, aliases, method, catalog_version, model, prompt_version)
					VALUES (?, ?, ?, ?, 'CURATED', ?, NULL, NULL)
					ON CONFLICT (revision_id) DO UPDATE SET name_ru=excluded.name_ru, category_ru=excluded.category_ru,
					    aliases=excluded.aliases, method='CURATED', catalog_version=excluded.catalog_version,
					    model=NULL, prompt_version=NULL, translated_at=CURRENT_TIMESTAMP
					WHERE nutrition_product_translations.method='MACHINE' AND nutrition_product_translations.reviewed=false
					""", target.revisionId(), entry.nameRu(), entry.categoryRu(), String.join(" ", entry.aliases()), set.version());
		}
		return new Result(set.products().size(), applied, set.products().size() - applied, !previous.isEmpty());
	}
	private CuratedProductSetConflictException conflict(String message) { return new CuratedProductSetConflictException(message); }
	private record Target(long revisionId, String name, String category, String version, CuratedProductSet.Entry entry) {}
	public record Result(int entries, int applied, int preserved, boolean repeated) {}
}
