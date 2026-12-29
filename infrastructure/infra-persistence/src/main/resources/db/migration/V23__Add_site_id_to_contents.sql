-- Migration: Add site_id to contents and ensure multi-tenant site indexing
ALTER TABLE contents ADD COLUMN IF NOT EXISTS site_id UUID REFERENCES sites(id) ON DELETE CASCADE;

-- Create indexes for single and composite instance + site filtering
CREATE INDEX IF NOT EXISTS idx_contents_site ON contents(site_id);
CREATE INDEX IF NOT EXISTS idx_contents_instance_site ON contents(instance_id, site_id);

-- Backfill site_id for contents that have page_id (from pages.site_id)
UPDATE contents c
SET site_id = p.site_id
FROM pages p
WHERE c.page_id = p.id AND c.site_id IS NULL;

-- Backfill any remaining contents without site_id to the earliest site in their instance
UPDATE contents c
SET site_id = (
    SELECT s.id FROM sites s
    WHERE s.instance_id = c.instance_id
    ORDER BY s.created_at ASC
    LIMIT 1
)
WHERE c.site_id IS NULL;
