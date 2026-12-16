-- Остаток товара на складе (MAR-108).
-- Существующие записи получают начальный остаток 100, чтобы демо-каталог оставался доступным для заказа,
-- после чего значение по умолчанию для новых строк сбрасывается в 0.
ALTER TABLE catalog.products
    ADD COLUMN IF NOT EXISTS stock INTEGER NOT NULL DEFAULT 100;

ALTER TABLE catalog.products
    ALTER COLUMN stock SET DEFAULT 0;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_products_stock_non_negative'
          AND conrelid = 'catalog.products'::regclass
    ) THEN
        ALTER TABLE catalog.products
            ADD CONSTRAINT chk_products_stock_non_negative CHECK (stock >= 0);
    END IF;
END $$;
