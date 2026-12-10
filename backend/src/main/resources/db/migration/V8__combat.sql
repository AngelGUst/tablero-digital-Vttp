-- Combate guiado (docs/plan-mejoras.md): el máster lo inicia, cada jugador tira la iniciativa de sus personajes
-- y el servidor ordena los turnos cuando no falta nadie.
ALTER TABLE vtt.initiative ALTER COLUMN value DROP NOT NULL;                 -- NULL = falta tirar
ALTER TABLE vtt.initiative ADD COLUMN roller_id UUID REFERENCES vtt.users(id) ON DELETE SET NULL; -- quién debe tirar
ALTER TABLE vtt.initiative ADD COLUMN dex INTEGER NOT NULL DEFAULT 10;        -- desempate: más Destreza primero
ALTER TABLE vtt.initiative ADD COLUMN tiebreak DOUBLE PRECISION NOT NULL DEFAULT random(); -- y si no, al azar

-- NULL: sin combate; rolling: esperando tiradas; active: turnos en marcha.
ALTER TABLE vtt.games ADD COLUMN combat_phase VARCHAR(10) CHECK (combat_phase IN ('rolling', 'active'));
UPDATE vtt.games SET combat_phase = 'active' WHERE id IN (SELECT DISTINCT game_id FROM vtt.initiative);
