import { useState, type FormEvent } from 'react';
import { api, ApiError } from '../../shared/api/http';
import { useLive, type ActorFull } from '../../shared/stores/liveStore';

const TYPE: Record<string, string> = { pc: 'PJ', npc: 'PNJ', monster: 'Monstruo' };

export function ActorsPanel({ gameId }: { gameId: string }) {
  const role = useLive((s) => s.role);
  const selfId = useLive((s) => s.selfId);
  const actors = useLive((s) => s.actors);
  const full = useLive((s) => s.actorsFull);
  const openActor = useLive((s) => s.openActor);
  const [open, setOpen] = useState(true);
  const [error, setError] = useState<string | null>(null);
  const master = role === 'master';
  const list = Object.values(actors).sort((a, b) => a.name.localeCompare(b.name));

  const run = async (fn: () => Promise<unknown>) => {
    setError(null);
    try { await fn(); } catch (e) { setError(e instanceof ApiError ? e.message : 'Error de conexión'); }
  };

  function create(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const d = new FormData(form);
    const name = String(d.get('name') ?? '').trim();
    const type = master ? String(d.get('type')) : 'pc';
    if (!name) return;
    void run(async () => {
      const a = await api<ActorFull>(`/games/${gameId}/actors`, { method: 'POST', body: JSON.stringify({ type, name }) });
      form.reset();
      useLive.getState().setActorFull(a);
      openActor(a.id);
    });
  }

  function toInitiative(id: string, name: string) {
    const raw = window.prompt(`Iniciativa de ${name} (vacío = tirar con su ficha):`);
    if (raw === null || Number.isNaN(Number(raw))) return;
    const value = raw.trim() === '' ? undefined : Number(raw);
    void run(() => api(`/games/${gameId}/initiative`, { method: 'POST', body: JSON.stringify({ name, value, actorId: id }) }));
  }

  const btn = 'rounded bg-panel-2 px-2 py-1 text-xs hover:bg-edge';

  return (
    <div className="pointer-events-auto rounded-lg border border-edge bg-panel/90 p-2 text-sm">
      <button className="w-full text-left font-title font-semibold" onClick={() => setOpen(!open)}>Fichas ({list.length}) {open ? '▾' : '▸'}</button>
      {open && (
        <div className="mt-2 space-y-2">
          {list.length === 0 && <p className="text-muted">Sin fichas.</p>}
          <ul className="space-y-1">
            {list.map((a) => {
              const mine = full[a.id]?.ownerId === selfId;
              return (
                <li key={a.id} className="flex items-center gap-1">
                  <button className="flex-1 truncate text-left hover:text-gold" onClick={() => openActor(a.id)}>
                    {mine && '★ '}{a.name} <span className="text-xs text-muted">{TYPE[a.type]}</span>
                  </button>
                  <span className="font-mono text-xs text-muted">
                    {a.hp ? `${a.hp.current}/${a.hp.max}` : ''}{a.ac !== null ? ` CA${a.ac}` : ''}
                  </span>
                  {master && <button className={btn} title="Añadir a la iniciativa" aria-label={`Añadir ${a.name} a la iniciativa`} onClick={() => toInitiative(a.id, a.name)}>⚔</button>}
                </li>
              );
            })}
          </ul>
          {role !== 'spectator' && (
            <form onSubmit={create} className="flex gap-1 border-t border-edge pt-2">
              <input name="name" required maxLength={200} placeholder={master ? 'Nueva ficha' : 'Nuevo personaje'} className="min-w-0 flex-1 rounded bg-bg px-1" />
              {master && (
                <select name="type" className="rounded bg-bg px-1 text-xs">
                  <option value="pc">PJ</option><option value="npc">PNJ</option><option value="monster">Monstruo</option>
                </select>
              )}
              <button className={btn}>Crear</button>
            </form>
          )}
          {error && <p role="alert" className="text-xs text-blood-soft">{error}</p>}
        </div>
      )}
    </div>
  );
}
