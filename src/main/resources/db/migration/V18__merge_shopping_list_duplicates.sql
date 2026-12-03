UPDATE shopping_list_items
SET amount = amount * 1000,
    unit = 'GRAM'
WHERE unit = 'KILOGRAM';

UPDATE shopping_list_items
SET amount = amount * 1000,
    unit = 'MILLILITER'
WHERE unit = 'LITER';

WITH grouped_items AS (
    SELECT MIN(id) AS kept_id,
           ingredient_id,
           unit,
           purchased,
           SUM(amount) AS total_amount
    FROM shopping_list_items
    GROUP BY ingredient_id, unit, purchased
    HAVING COUNT(*) > 1
),
updated_items AS (
    UPDATE shopping_list_items item
    SET amount = grouped.total_amount
    FROM grouped_items grouped
    WHERE item.id = grouped.kept_id
    RETURNING item.id
)
DELETE FROM shopping_list_items item
USING grouped_items grouped
WHERE item.ingredient_id = grouped.ingredient_id
  AND item.unit = grouped.unit
  AND item.purchased = grouped.purchased
  AND item.id <> grouped.kept_id;

ALTER TABLE shopping_list_items
    ADD CONSTRAINT uq_shopping_list_items_product_unit_state
        UNIQUE (ingredient_id, unit, purchased);
