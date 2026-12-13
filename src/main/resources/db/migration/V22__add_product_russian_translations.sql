-- Локализация привязана к неизменяемой ревизии, а не к продукту в целом.
-- Оригинальные описания, источники и показатели пищевой ценности не изменяются.
CREATE TABLE nutrition_product_translations (
    revision_id BIGINT PRIMARY KEY REFERENCES nutrition_product_revisions (id),
    name_ru VARCHAR(1000) NOT NULL CHECK (btrim(name_ru) <> ''),
    category_ru VARCHAR(300),
    aliases TEXT NOT NULL DEFAULT '',
    model VARCHAR(200) NOT NULL CHECK (btrim(model) <> ''),
    prompt_version VARCHAR(50) NOT NULL,
    reviewed BOOLEAN NOT NULL DEFAULT FALSE,
    translated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
