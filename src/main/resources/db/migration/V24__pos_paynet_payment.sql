-- Yangi to'lov turi: PAYNET (faqat qayd uchun). Idempotent (V22 qoidasi).
ALTER TABLE pos_payments DROP CONSTRAINT IF EXISTS pos_payments_method_check;
ALTER TABLE pos_payments ADD CONSTRAINT pos_payments_method_check CHECK (method IN ('CASH', 'CARD', 'CLICK', 'PAYME', 'PAYNET'));

ALTER TABLE pos_refund_payments DROP CONSTRAINT IF EXISTS pos_refund_payments_method_check;
ALTER TABLE pos_refund_payments ADD CONSTRAINT pos_refund_payments_method_check CHECK (method IN ('CASH', 'CARD', 'CLICK', 'PAYME', 'PAYNET'));
