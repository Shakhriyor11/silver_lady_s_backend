-- Qishki (qor) effekti bayrog'i.
-- Raqam V19: V15–V18 boshqa branchlarda band, kichikroq raqam production'da Flyway validate xatosini beradi.
ALTER TABLE site_settings
    ADD COLUMN IF NOT EXISTS snow_effect_enabled BOOLEAN NOT NULL DEFAULT FALSE;
