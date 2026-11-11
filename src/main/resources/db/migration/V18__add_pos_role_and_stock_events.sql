-- POS qurilma akkaunti uchun yangi rol (Hibernate yaratgan users_role_check faqat USER/ADMIN ga ruxsat berardi)
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;
ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('USER', 'ADMIN', 'POS'));

-- Kassadan kelgan ombor o'zgarishlari. event_id — kassa yaratgan UUID; takror yuborilgan hodisa
-- qoldiqni ikkinchi marta o'zgartirmaydi (PRIMARY KEY idempotentlikni ta'minlaydi).
-- product_id/size_entry_id ataylab FK emas: mahsulot butunlay o'chirilsa ham tarix saqlanadi.
CREATE TABLE IF NOT EXISTS pos_stock_events (
    event_id           UUID                     PRIMARY KEY,
    device_user_id     BIGINT                   NOT NULL,
    product_id         BIGINT                   NOT NULL,
    size_entry_id      BIGINT,
    reason             VARCHAR(10)              NOT NULL CHECK (reason IN ('SALE', 'RETURN', 'VOID')),
    requested_delta    INTEGER                  NOT NULL,
    applied_delta      INTEGER                  NOT NULL,
    shortfall          INTEGER                  NOT NULL DEFAULT 0,
    resulting_quantity INTEGER,
    status             VARCHAR(10)              NOT NULL CHECK (status IN ('APPLIED', 'REJECTED')),
    message            VARCHAR(255),
    occurred_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    received_at        TIMESTAMP(6) WITH TIME ZONE NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_pos_stock_events_received_at ON pos_stock_events (received_at);
CREATE INDEX IF NOT EXISTS idx_pos_stock_events_conflicts ON pos_stock_events (received_at)
    WHERE shortfall > 0 OR status = 'REJECTED';
