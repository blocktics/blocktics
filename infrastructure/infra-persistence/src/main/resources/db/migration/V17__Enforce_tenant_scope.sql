-- V17: impide que los sitios existan fuera de una instancia.
-- V16 debe haber realizado el backfill antes de aplicar esta restricción.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM public.sites WHERE instance_id IS NULL) THEN
        RAISE EXCEPTION 'No se puede cerrar el aislamiento: existen sitios sin instance_id';
    END IF;
END $$;

ALTER TABLE public.sites
    ALTER COLUMN instance_id SET NOT NULL;

CREATE INDEX IF NOT EXISTS idx_pages_instance_id ON public.pages(instance_id);
CREATE INDEX IF NOT EXISTS idx_contents_instance_id ON public.contents(instance_id);
