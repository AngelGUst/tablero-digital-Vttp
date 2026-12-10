import { useEffect, useState } from 'react';
import { createPortal } from 'react-dom';
import { api, ApiError } from '../../shared/api/http';
import { useLive } from '../../shared/stores/liveStore';
import { BestiaryEditor } from './BestiaryEditor';
import { GOBLIN_EXAMPLE, viewCenter, type BestiaryEntry } from './bestiary';

/**
 * Bestiario del máster: sus criaturas guardadas, comunes a todas sus partidas. "Añadir" saca ejemplares a la escena
 * activa, cada uno con su ficha y sus PG; la plantilla no cambia.
 */
export function BestiaryPanel({ gameId }: { gameId: string }) {
  const master = useLive((s) => s.role === 'master');
  const [open, setOpen] = useState(true);
  const [entries, setEntries] = useState<BestiaryEntry[] | null>(null);
  const [query, setQuery] = useState('');
  const [editing, setEditing] = useState<BestiaryEntry | 'new' | null>(null);
  const [adding, setAdding] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);

  useEffect(() => {
    if (!master) return;
    api<BestiaryEntry[]>('/bestiary').then(setEntries).catch(() => setError('No se pudo cargar el bestiario.'));
  }, [master]);

  if (!master) return null;

  const run = async (fn: () => Promise<void>) => {
    setError(null);
    setNotice(null);
    try { await fn(); } catch (e) { setError(e instanceof ApiError ? e.message : 'Error de conexión'); }
  };
  const upsert = (e: BestiaryEntry) =>
    setEntries((list) => [...(list ?? []).filter((x) => x.id !== e.id), e].sort((a, b) => a.name.localeCompare(b.name)));

  const addExample = () => run(async () => upsert(await api<BestiaryEntry>('/bestiary', { method: 'POST', body: JSON.stringify(GOBLIN_EXAMPLE) })));

  const shown = (entries ?? []).filter((e) => e.name.toLowerCase().includes(query.trim().toLowerCase()));
  const btn = 'rounded bg-panel-2 px-2 py-1 text-xs hover:bg-edge';

  return (
    <div className="pointer-events-auto rounded-lg border border-edge bg-panel/90 p-2 text-sm">
      <button className="w-full text-left font-title font-semibold" onClick={() => setOpen(!open)}>
        Bestiario ({entries?.length ?? '…'}) {open ? '▾' : '▸'}
      </button>
      {open && (
        <div className="mt-2 space-y-2">
          {entries && entries.length > 5 && (
            <input value={query} onChange={(e) => setQuery(e.target.value)} placeholder="Buscar…" aria-label="Buscar en el bestiario"
              className="w-full rounded bg-bg px-2 py-1" />
          )}
          {entries?.length === 0 && (
            <div className="space-y-1 text-xs text-muted">
              <p>Guarda aquí tus criaturas y úsalas en cualquier partida donde seas máster.</p>
              <button className={btn} onClick={() => void addExample()}>Añadir un Goblin de ejemplo</button>
            </div>
          )}
          <ul className="space-y-1">
            {shown.map((e) => (
              <li key={e.id}>
                <div className="flex items-center gap-1">
                  <button className="flex-1 truncate text-left hover:text-gold" title="Editar" onClick={() => setEditing(e)}>
                    {e.name} {e.data.monster?.cr && <span className="text-xs text-muted">VD {e.data.monster.cr}</span>}
                  </button>
                  <button className={btn} aria-expanded={adding === e.id} onClick={() => setAdding(adding === e.id ? null : e.id)}>Añadir</button>
                </div>
                {adding === e.id && (
                  <SpawnForm entry={e} onSpawn={(body) => run(async () => {
                    const c = viewCenter();
                    const made = await api<unknown[]>(`/games/${gameId}/bestiary/${e.id}/spawn`, {
                      method: 'POST', body: JSON.stringify({ ...body, x: c.x, y: c.y }),
                    });
                    setAdding(null);
                    setNotice(`${made.length} × ${e.name} en el mapa.`);
                  })} />
                )}
              </li>
            ))}
          </ul>
          <button className={`${btn} w-full`} onClick={() => setEditing('new')}>+ Nueva criatura</button>
          {notice && <p className="text-xs text-heal">{notice}</p>}
          {error && <p role="alert" className="text-xs text-blood-soft">{error}</p>}
        </div>
      )}
      {/* Portal: el panel vive en una columna posicionada y con scroll; la ventana debe cubrir toda la pantalla. */}
      {editing && createPortal(
        <BestiaryEditor entry={editing === 'new' ? null : editing} onClose={() => setEditing(null)}
          onSaved={(e) => { upsert(e); setEditing(null); }}
          onDeleted={(id) => { setEntries((l) => (l ?? []).filter((x) => x.id !== id)); setEditing(null); }} />,
        document.body,
      )}
    </div>
  );
}

function SpawnForm({ entry, onSpawn }: { entry: BestiaryEntry; onSpawn: (b: { count: number; hp: string; hidden: boolean }) => void }) {
  const [count, setCount] = useState(1);
  const [hp, setHp] = useState<'average' | 'roll'>('average');
  const [hidden, setHidden] = useState(false);
  const canRoll = !!entry.data.monster?.hpFormula;
  return (
    <form className="mt-1 space-y-1 rounded bg-black/25 p-2 text-xs"
      onSubmit={(e) => { e.preventDefault(); onSpawn({ count, hp: canRoll ? hp : 'average', hidden }); }}>
      <label className="flex items-center gap-2">Cantidad
        <input type="number" min={1} max={20} value={count} onChange={(e) => setCount(Math.min(20, Math.max(1, Number(e.target.value) || 1)))}
          className="w-14 rounded bg-bg px-1" />
      </label>
      <div className="flex items-center gap-2">PG
        <label className="flex items-center gap-1"><input type="radio" checked={hp === 'average'} onChange={() => setHp('average')} />{entry.data.hp?.max ?? '?'} (promedio)</label>
        {canRoll && <label className="flex items-center gap-1"><input type="radio" checked={hp === 'roll'} onChange={() => setHp('roll')} />tirar {entry.data.monster?.hpFormula}</label>}
      </div>
      <label className="flex items-center gap-1" title="Los jugadores no los ven hasta que los hagas visibles">
        <input type="checkbox" className="accent-arcane" checked={hidden} onChange={(e) => setHidden(e.target.checked)} />Ocultos para los jugadores
      </label>
      <button className="w-full rounded bg-gold px-2 py-1 font-medium text-bg hover:bg-gold/85">Añadir al mapa</button>
    </form>
  );
}
