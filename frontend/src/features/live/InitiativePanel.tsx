import { useState, type FormEvent } from 'react';
import { api, ApiError } from '../../shared/api/http';
import { useLive } from '../../shared/stores/liveStore';

/** Combate: tiradas pendientes, orden de turnos y controles del máster (contracts.md §7.9). */
export function InitiativePanel({ gameId, className = '' }: { gameId: string; className?: string }) {
  const role = useLive((s) => s.role);
  const init = useLive((s) => s.initiative);
  const selected = useLive((s) => (s.selectedId ? s.tokens[s.selectedId] : undefined));
  const tokens = useLive((s) => s.tokens);
  const [open, setOpen] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const master = role === 'master';
  const entries = init?.entries ?? [];
  const phase = init?.phase ?? null;
  const rolling = phase === 'rolling';
  const pending = entries.filter((e) => e.value === null).length;

  const run = async (fn: () => Promise<unknown>) => {
    setError(null);
    try { await fn(); } catch (e) { setError(e instanceof ApiError ? e.message : 'Error de conexión'); }
  };

  const move = (i: number, dir: -1 | 1) => {
    const ids = entries.map((e) => e.id);
    const j = i + dir;
    if (j < 0 || j >= ids.length) return;
    [ids[i], ids[j]] = [ids[j], ids[i]];
    void run(() => api(`/games/${gameId}/initiative/order`, { method: 'PUT', body: JSON.stringify({ ids }) }));
  };

  function add(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const d = new FormData(form);
    const name = String(d.get('name') ?? '').trim();
    const raw = String(d.get('value') ?? '').trim();
    const value = raw === '' ? undefined : Number(raw); // vacío: el servidor tira 1d20 + Destreza + bono
    if (Number.isNaN(value) || (!name && !selected)) return;
    void run(async () => {
      await api(`/games/${gameId}/initiative`, {
        method: 'POST',
        body: JSON.stringify({ name: name || undefined, value, tokenId: name ? undefined : selected?.id }),
      });
      form.reset();
    });
  }

  const end = () => {
    if (confirm('¿Terminar el combate?')) void run(() => api(`/games/${gameId}/combat/end`, { method: 'POST' }));
  };

  const btn = 'rounded bg-panel-2 px-2 py-1 text-xs hover:bg-edge disabled:opacity-40';
  const title = rolling ? '⚔ Combate · tirando iniciativa' : phase === 'active' ? `⚔ Combate · Ronda ${init?.round ?? 1}` : 'Combate';

  return (
    <div className={`pointer-events-auto rounded-lg border bg-panel/90 p-2 text-sm ${phase ? 'border-blood' : 'border-edge'} ${className}`}>
      <button className="w-full text-left font-title font-semibold" onClick={() => setOpen(!open)}>
        {title} {open ? '▾' : '▸'}
      </button>
      {open && (
        <div className="mt-2 space-y-2">
          {init?.turnHidden && <p className="text-xs text-warn">Es el turno de alguien que no ves…</p>}
          {!phase && <p className="text-muted">{master ? 'Sin combate. Usa ⚔ Combate arriba para empezar.' : 'Sin combate.'}</p>}
          {rolling && <p className="text-xs text-muted">Faltan {pending} {pending === 1 ? 'tirada' : 'tiradas'}.</p>}
          <ol className="max-h-56 space-y-1 overflow-y-auto">
            {entries.map((en, i) => {
              const hidden = en.tokenId ? tokens[en.tokenId]?.visible === false : false;
              const turn = en.id === init?.turnId;
              return (
                <li key={en.id} className={`flex items-center gap-1 rounded px-1 ${turn ? 'bg-gold/20 font-bold' : ''}`}>
                  <span className="w-4 text-gold">{turn ? '▶' : ''}</span>
                  {en.value === null ? (
                    <span className="w-12 text-center" title="Esperando su tirada">⏳</span>
                  ) : master && !rolling ? (
                    <input type="number" defaultValue={en.value} key={`${en.id}:${en.value}`} aria-label={`Iniciativa de ${en.name}`}
                      className="w-12 rounded bg-bg px-1 text-center"
                      onBlur={(e) => { const v = Number(e.target.value); if (!Number.isNaN(v) && v !== en.value) void run(() => api(`/initiative/${en.id}`, { method: 'PATCH', body: JSON.stringify({ value: v }) })); }} />
                  ) : (
                    <span className="w-12 text-center font-mono">{rolling ? '✓ ' : ''}{en.value}</span>
                  )}
                  <span className={`flex-1 truncate ${en.value === null ? 'text-muted' : ''}`}>
                    {en.name}{en.value === null && ' (esperando)'}{hidden && <span title="Oculto a los jugadores"> 👁‍🗨</span>}
                  </span>
                  {master && en.value === null && (
                    <button className={btn} aria-label={`Tirar por ${en.name}`} title="Tirar por él"
                      onClick={() => void run(() => api(`/initiative/${en.id}/roll`, { method: 'POST', body: '{}' }))}>🎲</button>
                  )}
                  {master && !rolling && (
                    <>
                      <button className={btn} aria-label="Subir" disabled={i === 0} onClick={() => move(i, -1)}>↑</button>
                      <button className={btn} aria-label="Bajar" disabled={i === entries.length - 1} onClick={() => move(i, 1)}>↓</button>
                    </>
                  )}
                  {master && <button className={btn} aria-label={`Quitar a ${en.name}`} onClick={() => void run(() => api(`/initiative/${en.id}`, { method: 'DELETE' }))}>✕</button>}
                </li>
              );
            })}
          </ol>
          {master && phase && (
            <>
              <div className="flex gap-1">
                {rolling ? (
                  <button className={`${btn} flex-1 bg-gold/30`} onClick={() => void run(() => api(`/games/${gameId}/combat/roll-pending`, { method: 'POST' }))}>
                    Tirar por los que faltan
                  </button>
                ) : (
                  <button className={`${btn} flex-1 bg-gold/30`} onClick={() => void run(() => api(`/games/${gameId}/initiative/next`, { method: 'POST' }))}>
                    Siguiente turno
                  </button>
                )}
                <button className={btn} onClick={end}>Terminar combate</button>
              </div>
              <form onSubmit={add} className="flex gap-1 border-t border-edge pt-2">
                <input name="value" type="number" placeholder="🎲" title="Vacío: tira 1d20 + Destreza + bono de iniciativa de la ficha" aria-label="Valor de iniciativa (vacío para tirar)" className="w-14 rounded bg-bg px-1" />
                <input name="name" placeholder={selected ? `Nombre (vacío = ${selected.name})` : 'Nombre'} maxLength={200} className="min-w-0 flex-1 rounded bg-bg px-1" />
                <button className={btn}>Añadir</button>
              </form>
              <p className="text-xs text-muted">Sin nombre, se añade el token seleccionado. Sin valor, se tira con su ficha.</p>
            </>
          )}
          {error && <p role="alert" className="text-xs text-blood-soft">{error}</p>}
        </div>
      )}
    </div>
  );
}
