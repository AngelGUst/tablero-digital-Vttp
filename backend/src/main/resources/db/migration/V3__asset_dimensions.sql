-- Dimensiones de las imágenes subidas (las necesita el tamaño de la escena).
ALTER TABLE vtt.assets ADD COLUMN width INTEGER, ADD COLUMN height INTEGER;
