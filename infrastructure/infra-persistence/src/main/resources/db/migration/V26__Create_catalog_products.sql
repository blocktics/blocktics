-- Flyway Migration para tabla cms_products generada por BlockTics Service Builder
CREATE TABLE IF NOT EXISTS cms_products (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    instance_id UUID NOT NULL REFERENCES instances(id) ON DELETE CASCADE,
    title VARCHAR(255) NOT NULL,
    sku VARCHAR(50) NOT NULL,
    price NUMERIC(12, 2) NOT NULL CHECK (price >= 0.01),
    description TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    created_by UUID,
    updated_by UUID,
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_cms_products_tenant UNIQUE (instance_id, sku)
);

CREATE INDEX IF NOT EXISTS idx_cms_products_instance ON cms_products(instance_id);
