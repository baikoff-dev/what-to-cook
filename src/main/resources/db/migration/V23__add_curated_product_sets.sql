CREATE TABLE nutrition_translation_catalogs (
    version VARCHAR(100) PRIMARY KEY CHECK (btrim(version) <> ''),
    file_hash CHAR(64) NOT NULL,
    entry_count INTEGER NOT NULL CHECK (entry_count BETWEEN 1 AND 1000),
    imported_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

ALTER TABLE nutrition_product_translations
    ALTER COLUMN model DROP NOT NULL,
    ALTER COLUMN prompt_version DROP NOT NULL,
    ADD COLUMN method VARCHAR(20) NOT NULL DEFAULT 'MACHINE',
    ADD COLUMN catalog_version VARCHAR(100) REFERENCES nutrition_translation_catalogs (version),
    ADD CONSTRAINT ck_product_translation_origin CHECK (
        (method = 'MACHINE' AND model IS NOT NULL AND prompt_version IS NOT NULL AND catalog_version IS NULL)
        OR (method = 'CURATED' AND model IS NULL AND prompt_version IS NULL AND catalog_version IS NOT NULL)
    );
