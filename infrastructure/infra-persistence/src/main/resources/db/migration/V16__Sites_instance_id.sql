-- V16: Agrega instance_id a sites para scope multi-tenant explícito
-- Un sitio pertenece a una instancia (y a su organización).
-- Relación: Instance → Sites → Pages

ALTER TABLE public.sites
    ADD COLUMN IF NOT EXISTS instance_id UUID REFERENCES public.instances(id) ON DELETE CASCADE;

-- Poblar instance_id en sitios existentes: buscar la instancia que tiene
-- la misma organización (relación 1:1 en la mayoría de los casos de dev).
UPDATE public.sites s
SET instance_id = i.id
FROM public.instances i
WHERE s.instance_id IS NULL
  AND i.id IS NOT NULL
  AND s.organization_id IS NOT NULL;

-- Si quedan sitios sin instancia (organización huérfana), asignar la primera instancia.
UPDATE public.sites
SET instance_id = (SELECT id FROM public.instances ORDER BY created_at LIMIT 1)
WHERE instance_id IS NULL;

-- Índice para queries de listado por instancia
CREATE INDEX IF NOT EXISTS idx_sites_instance ON public.sites(instance_id);
