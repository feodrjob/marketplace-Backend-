-- MAR-98, MAR-100 (max), MAR-101, MAR-102, MAR-106:
-- расширенные статусы товара, агрегаты рейтинга/избранного, модерация, жалобы, отзывы.

DO $$
BEGIN
    IF EXISTS (
        SELECT 1 FROM pg_constraint
        WHERE conname = 'chk_products_status'
          AND conrelid = 'catalog.products'::regclass
    ) THEN
        ALTER TABLE catalog.products DROP CONSTRAINT chk_products_status;
    END IF;
END $$;

ALTER TABLE catalog.products
    ADD CONSTRAINT chk_products_status
        CHECK (status IN ('PENDING_MODERATION', 'ACTIVE', 'HIDDEN', 'REJECTED', 'BLOCKED', 'ARCHIVED'));

ALTER TABLE catalog.products
    ADD COLUMN IF NOT EXISTS rating_avg DOUBLE PRECISION NOT NULL DEFAULT 0.0,
    ADD COLUMN IF NOT EXISTS reviews_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS favorites_count INTEGER NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS moderation_case_id UUID,
    ADD COLUMN IF NOT EXISTS moderation_comment TEXT,
    ADD COLUMN IF NOT EXISTS blocked_reason TEXT;

CREATE INDEX IF NOT EXISTS idx_products_rating_avg ON catalog.products (rating_avg DESC, id ASC);
CREATE INDEX IF NOT EXISTS idx_products_favorites_count ON catalog.products (favorites_count DESC, id ASC);

-- MAR-106: избранные товары покупателей
CREATE TABLE IF NOT EXISTS catalog.favorites (
    user_id    UUID NOT NULL,
    product_id UUID NOT NULL REFERENCES catalog.products (id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (user_id, product_id)
);
CREATE INDEX IF NOT EXISTS idx_favorites_product_id ON catalog.favorites (product_id);
CREATE INDEX IF NOT EXISTS idx_favorites_user_created ON catalog.favorites (user_id, created_at DESC);

-- MAR-100 (max): отзывы с markdown и вложениями
CREATE TABLE IF NOT EXISTS catalog.reviews (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    product_id    UUID NOT NULL REFERENCES catalog.products (id) ON DELETE CASCADE,
    author_id     UUID NOT NULL,
    author_name   VARCHAR(255),
    rating        SMALLINT NOT NULL CHECK (rating BETWEEN 1 AND 5),
    body_markdown TEXT,
    status        VARCHAR(16) NOT NULL DEFAULT 'VISIBLE' CHECK (status IN ('VISIBLE', 'HIDDEN', 'DELETED')),
    created_at    TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_reviews_product_author UNIQUE (product_id, author_id)
);
CREATE INDEX IF NOT EXISTS idx_reviews_product_status ON catalog.reviews (product_id, status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_reviews_author_id ON catalog.reviews (author_id);

CREATE TABLE IF NOT EXISTS catalog.review_media (
    review_id  UUID NOT NULL REFERENCES catalog.reviews (id) ON DELETE CASCADE,
    media_id   UUID NOT NULL,
    sort_order INT NOT NULL DEFAULT 0,
    PRIMARY KEY (review_id, media_id)
);
CREATE INDEX IF NOT EXISTS idx_review_media_media_id ON catalog.review_media (media_id);

-- MAR-101: единая заявка и тред модерации на сущность (товар / отзыв)
CREATE TABLE IF NOT EXISTS catalog.moderation_cases (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_type       VARCHAR(16) NOT NULL CHECK (entity_type IN ('PRODUCT', 'REVIEW')),
    entity_id         UUID NOT NULL,
    status            VARCHAR(24) NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'CHANGES_REQUESTED', 'APPROVED', 'REJECTED')),
    last_comment      TEXT,
    changed_fields    TEXT,
    entity_snapshot   TEXT,
    previous_snapshot TEXT,
    created_at        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at        TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_moderation_cases_entity UNIQUE (entity_type, entity_id)
);
CREATE INDEX IF NOT EXISTS idx_moderation_cases_status ON catalog.moderation_cases (status, updated_at DESC);

CREATE TABLE IF NOT EXISTS catalog.moderation_events (
    id          UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    case_id     UUID NOT NULL REFERENCES catalog.moderation_cases (id) ON DELETE CASCADE,
    type        VARCHAR(24) NOT NULL CHECK (type IN ('SUBMITTED', 'RESUBMITTED', 'COMMENT', 'APPROVED', 'REJECTED')),
    author_id   UUID,
    author_role VARCHAR(16) NOT NULL CHECK (author_role IN ('SELLER', 'ADMIN', 'SYSTEM')),
    comment     TEXT,
    created_at  TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_moderation_events_case_id ON catalog.moderation_events (case_id, created_at ASC);

-- MAR-102: жалобы пользователей на товары и отзывы
CREATE TABLE IF NOT EXISTS catalog.reports (
    id                 UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    entity_type        VARCHAR(16) NOT NULL CHECK (entity_type IN ('PRODUCT', 'REVIEW')),
    entity_id          UUID NOT NULL,
    reporter_id        UUID NOT NULL,
    target_title       VARCHAR(500),
    target_author_id   UUID,
    reason_category    VARCHAR(32) NOT NULL CHECK (reason_category IN ('SPAM', 'PROHIBITED_CONTENT', 'FRAUD', 'OFFENSIVE', 'OTHER')),
    comment            TEXT,
    status             VARCHAR(16) NOT NULL DEFAULT 'OPEN' CHECK (status IN ('OPEN', 'RESOLVED', 'DISMISSED')),
    resolution_action  VARCHAR(24) CHECK (resolution_action IS NULL OR resolution_action IN ('DISMISS', 'HIDE_ENTITY', 'BLOCK_ENTITY', 'DELETE_ENTITY')),
    resolution_comment TEXT,
    resolved_by        UUID,
    resolved_at        TIMESTAMPTZ,
    created_at         TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_reports_status ON catalog.reports (status, created_at DESC);
CREATE INDEX IF NOT EXISTS idx_reports_entity ON catalog.reports (entity_type, entity_id);
