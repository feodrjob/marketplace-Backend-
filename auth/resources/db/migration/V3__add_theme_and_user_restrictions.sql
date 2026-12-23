-- MAR-99 (max): предпочтение темы оформления для синхронизации между устройствами
ALTER TABLE auth.users
    ADD COLUMN IF NOT EXISTS theme VARCHAR(16) NOT NULL DEFAULT 'SYSTEM'
        CHECK (theme IN ('LIGHT', 'DARK', 'SYSTEM'));

-- MAR-102 и MAR-100 (max): единая таблица ограничений аккаунтов (LOGIN — бан, REVIEWS — запрет отзывов)
CREATE TABLE IF NOT EXISTS auth.user_restrictions (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID NOT NULL REFERENCES auth.users (id) ON DELETE CASCADE,
    type       VARCHAR(16) NOT NULL CHECK (type IN ('LOGIN', 'REVIEWS')),
    reason     VARCHAR(500) NOT NULL,
    created_by UUID REFERENCES auth.users (id) ON DELETE SET NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at TIMESTAMPTZ,
    CONSTRAINT uq_user_restrictions_user_type UNIQUE (user_id, type)
);

CREATE INDEX IF NOT EXISTS idx_user_restrictions_user_id ON auth.user_restrictions (user_id);
CREATE INDEX IF NOT EXISTS idx_user_restrictions_type_expires ON auth.user_restrictions (type, expires_at);
