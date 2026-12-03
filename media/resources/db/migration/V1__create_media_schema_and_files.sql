CREATE SCHEMA IF NOT EXISTS media;

CREATE TABLE media.media_files (
    id UUID PRIMARY KEY,
    owner_id UUID NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(32) NOT NULL CHECK (content_type IN ('image/jpeg', 'image/png', 'image/webp')),
    size_bytes BIGINT NOT NULL CHECK (size_bytes > 0 AND size_bytes <= 10485760),
    status VARCHAR(16) NOT NULL CHECK (status IN ('PENDING', 'CONFIRMED')),
    public_url TEXT,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL,
    CHECK ((status = 'PENDING' AND public_url IS NULL) OR (status = 'CONFIRMED' AND public_url IS NOT NULL))
);

CREATE INDEX idx_media_files_owner ON media.media_files(owner_id);
