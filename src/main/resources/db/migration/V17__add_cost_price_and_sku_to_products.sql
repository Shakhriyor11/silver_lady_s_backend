-- POS kassa uchun: tannarx (faqat admin/POS ko'radi) va artikul
ALTER TABLE products ADD COLUMN IF NOT EXISTS cost_price NUMERIC(19, 2);
ALTER TABLE products ADD COLUMN IF NOT EXISTS sku VARCHAR(64);

ALTER TABLE products DROP CONSTRAINT IF EXISTS chk_products_cost_price_non_negative;
ALTER TABLE products ADD CONSTRAINT chk_products_cost_price_non_negative CHECK (cost_price IS NULL OR cost_price >= 0);

CREATE UNIQUE INDEX IF NOT EXISTS uk_products_sku ON products (sku);
