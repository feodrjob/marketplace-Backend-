-- MAR-98 (max) и MAR-100 (max): поддержка коротких видео, purpose=REVIEW,
-- метаданных обработки (PROCESSING/FAILED), постера и адаптивных вариантов.
DO $$
DECLARE
    r RECORD;
BEGIN
    FOR r IN
        SELECT conname
        FROM pg_constraint
        WHERE conrelid = 'media.media_files'::regclass
          AND contype = 'c'
    LOOP
        EXECUTE format('ALTER TABLE media.media_files DROP CONSTRAINT %I', r.conname);
    END LOOP;
END $$;

ALTER TABLE media.media_files
    ADD COLUMN IF NOT EXISTS kind VARCHAR(16) NOT NULL DEFAULT 'IMAGE',
    ADD COLUMN IF NOT EXISTS purpose VARCHAR(16) NOT NULL DEFAULT 'PRODUCT',
    ADD COLUMN IF NOT EXISTS width INTEGER,
    ADD COLUMN IF NOT EXISTS height INTEGER,
    ADD COLUMN IF NOT EXISTS duration_seconds DOUBLE PRECISION,
    ADD COLUMN IF NOT EXISTS poster_url TEXT,
    ADD COLUMN IF NOT EXISTS failure_reason VARCHAR(500);

ALTER TABLE media.media_files
    ADD CONSTRAINT chk_media_content_type
        CHECK (content_type IN ('image/jpeg', 'image/png', 'image/webp', 'video/mp4', 'video/webm', 'video/quicktime')),
    ADD CONSTRAINT chk_media_size_bytes
        CHECK (size_bytes > 0 AND size_bytes <= 52428800),
    ADD CONSTRAINT chk_media_status
        CHECK (status IN ('PENDING', 'PROCESSING', 'CONFIRMED', 'FAILED')),
    ADD CONSTRAINT chk_media_kind
        CHECK (kind IN ('IMAGE', 'VIDEO')),
    ADD CONSTRAINT chk_media_purpose
        CHECK (purpose IN ('PRODUCT', 'REVIEW')),
    ADD CONSTRAINT chk_media_confirmed_url
        CHECK (status <> 'CONFIRMED' OR public_url IS NOT NULL);
