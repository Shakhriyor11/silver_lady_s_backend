-- Kassa katalogi "o'zgarganlar" ro'yxati (GET /api/pos/catalog/changes) products.updated_at'ga tayanadi.
-- Hibernate uni faqat mahsulotning O'ZI o'zgarganda yangilaydi; razmer qoldig'i, rasm yoki kategoriya o'zgarishi
-- (masalan jami o'zgarmay razmer nomi almashsa) updated_at'ni yangilamasdi va kassa o'zgarishni ko'rmay qolardi.
-- Quyidagi triggerlar shu bo'shliqni yopadi. Idempotent (V22 qoidasi).

CREATE OR REPLACE FUNCTION pos_touch_product() RETURNS trigger AS $$
DECLARE
    pid BIGINT;
BEGIN
    IF TG_OP = 'DELETE' THEN
        pid := OLD.product_id;
    ELSE
        pid := NEW.product_id;
    END IF;
    UPDATE products SET updated_at = now() WHERE id = pid;
    RETURN NULL;
END;
$$ LANGUAGE plpgsql;

CREATE OR REPLACE TRIGGER pos_touch_product_size_stock
    AFTER INSERT OR UPDATE OR DELETE ON product_size_stock
    FOR EACH ROW EXECUTE FUNCTION pos_touch_product();

CREATE OR REPLACE TRIGGER pos_touch_product_images
    AFTER INSERT OR UPDATE OR DELETE ON product_images
    FOR EACH ROW EXECUTE FUNCTION pos_touch_product();

CREATE OR REPLACE TRIGGER pos_touch_product_categories
    AFTER INSERT OR UPDATE OR DELETE ON product_categories
    FOR EACH ROW EXECUTE FUNCTION pos_touch_product();
