import { useState, type FormEvent } from 'react';
import { api, ApiError } from '../../shared/api/http';
import { useLive } from '../../shared/stores/liveStore';

export function InitiativePanel({ gameId, className = '' }: { gameId: string; className?: string }) {
  const role = useLive((s) => s.role);
  const init = useLive((s) => s.initiative);
  const selected = useLive((s) => (s.selectedId ? s.tokens[s.selectedId] : undefined));
  const [open, setOpen] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const master = role === 'master';
  const entries = init?.entries ?? [];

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

  const sortByValue = () => {
    const ids = [...entries].sort((a, b) => b.value - a.value).map((e) => e.id);
    void run(() => api(`/games/${gameId}/initiative/order`, { method: 'PUT', body: JSON.stringify({ ids }) }));
  };

  function add(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const d = new FormData(form);
    const name = String(d.get('name') ?? '').trim();
    const value = Number(d.get('value'));
    if (Number.isNaN(value) || (!name && !selected)) return;
    void run(async () => {
      await api(`/games/${gameId}/initiative`, {
        method: 'POST',
        body: JSON.stringify({ name: name || undefined, value, tokenId: name ? undefined : selected?.id }),
      });
      form.reset();
    });
  }

  const btn = 'rounded bg-slate-700 px-2 py-1 text-xs hover:bg-slate-600 disabled:opacity-40';

  return (
    <div className={`pointer-events-auto rounded-lg bg-black/60 p-2 text-sm ${className}`}>
      <button className="w-full text-left font-semibold" onClick={() => setOpen(!open)}>
        Iniciativa {init?.round ? `· Ronda ${init.round}` : ''} {open ? '▾' : '▸'}
      </button>
      {open && (
        <div className="mt-2 space-y-2">
          {init?.turnHidden && <p className="text-xs text-yellow-300">Es el turno de alguien que no ves…</p>}
          {entries.length === 0 && <p className="text-white/50">Sin combate.</p>}
          <ol className="max-h-56 space-y-1 overflow-y-auto">
            {entries.map((en, i) => (
              <li key={en.id} className={`flex items-center gap-1 rounded px-1 ${en.id === init?.turnId ? 'bg-sky-900/70 font-bold' : ''}`}>
                <span className="w-4 text-sky-300">{en.id === init?.turnId ? '▶' : ''}</span>
                {master ? (
                  <input type="number" defaultValue={en.value} key={`${en.id}:${en.value}`} aria-label={`Iniciativa de ${en.name}`}
                    className="w-12 rounded bg-[#1d2029] px-1 text-center"
                    onBlur={(e) => { const v = Number(e.target.value); if (!Number.isNaN(v) && v !== en.value) void run(() => api(`/initiative/${en.id}`, { method: 'PATCH', body: JSON.stringify({ value: v }) })); }} />
                ) : (
                  <span className="w-8 text-center font-mono">{en.value}</span>
                )}
                <span className="flex-1 truncate">{en.name}</span>
                {master && (
                  <>
                    <button className={btn} aria-label="Subir" disabled={i === 0} onClick={() => move(i, -1)}>↑</button>
                    <button className={btn} aria-label="Bajar" disabled={i === entries.length - 1} onClick={() => move(i, 1)}>↓</button>
                    <button className={btn} aria-label="Quitar" onClick={() => void run(() => api(`/initiative/${en.id}`, { method: 'DELETE' }))}>✕</button>
                  </>
                )}
              </li>
            ))}
          </ol>
          {master && (
            <>
              <div className="flex gap-1">
                <button className={`${btn} flex-1`} disabled={entries.length === 0} onClick={() => void run(() => api(`/games/${gameId}/initiative/next`, { method: 'POST' }))}>
                  Siguiente turno
                </button>
                <button className={btn} disabled={entries.length < 2} onClick={sortByValue} title="Ordenar por valor">⇅</button>
                <button className={btn} disabled={entries.length === 0}
                  onClick={() => { if (confirm('¿Terminar el combate y vaciar la iniciativa?')) void run(() => api(`/games/${gameId}/initiative/end`, { method: 'POST' })); }}>
                  Fin
                </button>
              </div>
              <form onSubmit={add} className="flex gap-1 border-t border-white/10 pt-2">
                <input name="value" type="number" required placeholder="Valor" aria-label="Valor de iniciativa" className="w-14 rounded bg-[#1d2029] px-1" />
                <input name="name" placeholder={selected ? `Nombre (vacío = ${selected.name})` : 'Nombre'} maxLength={200} className="min-w-0 flex-1 rounded bg-[#1d2029] px-1" />
                <button className={btn}>Añadir</button>
              </form>
              <p className="text-xs text-white/40">Sin nombre, se añade el token seleccionado.</p>
            </>
          )}
          {error && <p role="alert" className="text-xs text-red-400">{error}</p>}
        </div>
      )}
    </div>
  );
}
