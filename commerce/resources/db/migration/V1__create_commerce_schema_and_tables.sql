CREATE SCHEMA IF NOT EXISTS commerce;

CREATE SEQUENCE IF NOT EXISTS commerce.order_number_seq START 1;

CREATE TABLE IF NOT EXISTS commerce.wallets (
    buyer_id   UUID PRIMARY KEY,
    balance    BIGINT      NOT NULL DEFAULT 0,
    version    BIGINT      NOT NULL DEFAULT 0,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_wallets_balance_non_negative CHECK (balance >= 0)
);

CREATE TABLE IF NOT EXISTS commerce.orders (
    id                   UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_number         VARCHAR(64) NOT NULL,
    buyer_id             UUID        NOT NULL,
    seller_id            UUID        NOT NULL,
    seller_name_snapshot VARCHAR(255),
    total_amount         BIGINT      NOT NULL,
    status               VARCHAR(32) NOT NULL,
    created_at           TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at           TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_orders_order_number UNIQUE (order_number),
    CONSTRAINT chk_orders_total_positive CHECK (total_amount > 0),
    CONSTRAINT chk_orders_status CHECK (status IN ('PAID', 'IN_PROGRESS', 'COMPLETED', 'CANCELLED'))
);

CREATE TABLE IF NOT EXISTS commerce.order_items (
    id                      UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id                UUID         NOT NULL REFERENCES commerce.orders (id) ON DELETE CASCADE,
    product_id              UUID         NOT NULL,
    title_snapshot          VARCHAR(255) NOT NULL,
    price_snapshot          BIGINT       NOT NULL,
    image_media_id_snapshot UUID,
    quantity                INT          NOT NULL,
    subtotal                BIGINT       NOT NULL,
    CONSTRAINT chk_order_items_price_positive CHECK (price_snapshot > 0),
    CONSTRAINT chk_order_items_quantity_positive CHECK (quantity > 0),
    CONSTRAINT chk_order_items_subtotal_positive CHECK (subtotal > 0)
);

CREATE TABLE IF NOT EXISTS commerce.bonus_transactions (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    buyer_id        UUID        NOT NULL,
    amount          BIGINT      NOT NULL,
    operation_type  VARCHAR(32) NOT NULL,
    order_id        UUID        REFERENCES commerce.orders (id) ON DELETE RESTRICT,
    admin_user_id   UUID,
    reason          TEXT        NOT NULL,
    idempotency_key VARCHAR(128),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_bonus_tx_operation_type CHECK (operation_type IN ('SELF_TOPUP', 'ADMIN_TOPUP', 'ORDER_PAYMENT', 'ORDER_REFUND')),
    CONSTRAINT chk_bonus_tx_reason_not_blank CHECK (length(trim(reason)) > 0)
);

CREATE TABLE IF NOT EXISTS commerce.cart_items (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    buyer_id   UUID        NOT NULL,
    product_id UUID        NOT NULL,
    quantity   INT         NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_cart_items_buyer_product UNIQUE (buyer_id, product_id),
    CONSTRAINT chk_cart_items_quantity_positive CHECK (quantity > 0)
);

CREATE TABLE IF NOT EXISTS commerce.idempotency_keys (
    idempotency_key VARCHAR(128) NOT NULL,
    actor_id        UUID         NOT NULL,
    operation       VARCHAR(32)  NOT NULL,
    request_hash    VARCHAR(64)  NOT NULL,
    response_status INT          NOT NULL,
    response_body   TEXT         NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (idempotency_key, actor_id, operation),
    CONSTRAINT chk_idempotency_operation CHECK (operation IN ('CHECKOUT', 'SELF_TOPUP', 'ADMIN_TOPUP'))
);

CREATE INDEX IF NOT EXISTS idx_orders_buyer_created ON commerce.orders (buyer_id, created_at DESC, id ASC);
CREATE INDEX IF NOT EXISTS idx_orders_seller_created ON commerce.orders (seller_id, created_at DESC, id ASC);
CREATE INDEX IF NOT EXISTS idx_orders_status ON commerce.orders (status);
CREATE INDEX IF NOT EXISTS idx_order_items_order_id ON commerce.order_items (order_id);
CREATE INDEX IF NOT EXISTS idx_order_items_product_id ON commerce.order_items (product_id);
CREATE INDEX IF NOT EXISTS idx_bonus_tx_buyer_created ON commerce.bonus_transactions (buyer_id, created_at DESC, id ASC);
CREATE INDEX IF NOT EXISTS idx_cart_items_buyer_created ON commerce.cart_items (buyer_id, created_at ASC, id ASC);
