-- Vigencia de los contenidos: días en que se muestran en el sitio (RULE-CONTENT-007). Sin fechas, siempre visibles.

ALTER TABLE contents
    ADD COLUMN visible_from   DATE,
    ADD COLUMN visible_until  DATE,
    ADD COLUMN visible_yearly BOOLEAN NOT NULL DEFAULT FALSE;
