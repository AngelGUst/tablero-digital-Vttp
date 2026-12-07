import { useState, type FormEvent } from 'react';
import { api, ApiError } from '../../shared/api/http';
import { useLive } from '../../shared/stores/liveStore';

interface Asset { key: string }

export function ScenePanel({ gameId }: { gameId: string }) {
  const role = useLive((s) => s.role);
  const scenes = useLive((s) => s.scenes);
  const activeId = useLive((s) => s.sceneId);
  const [open, setOpen] = useState(true);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const master = role === 'master';

  const run = async (fn: () => Promise<unknown>) => {
    setBusy(true);
    setError(null);
    try { await fn(); } catch (e) { setError(e instanceof ApiError ? e.message : 'Error de conexión'); }
    finally { setBusy(false); }
  };

  async function create(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const data = new FormData(form);
    const name = String(data.get('name') ?? '').trim();
    const file = data.get('map') as File | null;
    await run(async () => {
      let mapKey: string | undefined;
      if (file && file.size > 0) {
        const up = new FormData();
        up.set('kind', 'map');
        up.set('file', file);
        mapKey = (await api<Asset>(`/games/${gameId}/files`, { method: 'POST', body: up })).key;
      }
      await api(`/games/${gameId}/scenes`, { method: 'POST', body: JSON.stringify({ name, mapKey }) });
      form.reset();
    });
  }

  const btn = 'rounded bg-slate-700 px-2 py-1 text-xs hover:bg-slate-600 disabled:opacity-50';

  return (
    <div className="pointer-events-auto absolute right-3 top-14 w-64 rounded-lg bg-black/60 p-2 text-sm">
      <button className="w-full text-left font-semibold" onClick={() => setOpen(!open)}>
        Escenas {open ? '▾' : '▸'}
      </button>
      {open && (
        <div className="mt-2 space-y-2">
          {scenes.length === 0 && <p className="text-white/50">Sin escenas.</p>}
          <ul className="space-y-1">
            {scenes.map((s) => (
              <li key={s.id} className="flex items-center gap-1">
                <span className={`flex-1 truncate ${s.id === activeId ? 'font-bold text-sky-300' : ''}`}>
                  {s.id === activeId && '● '}{s.name}
                </span>
                {master && s.id !== activeId && (
                  <button disabled={busy} className={btn} onClick={() => run(() => api(`/scenes/${s.id}/activate`, { method: 'POST' }))}>
                    Activar
                  </button>
                )}
                {master && (
                  <button disabled={busy} className={btn} title="Borrar"
                    onClick={() => { if (confirm(`¿Borrar la escena "${s.name}" y sus tokens?`)) void run(() => api(`/scenes/${s.id}`, { method: 'DELETE' })); }}>
                    ✕
                  </button>
                )}
              </li>
            ))}
          </ul>
          {master && (
            <form onSubmit={create} className="space-y-1 border-t border-white/10 pt-2">
              <input name="name" required maxLength={200} placeholder="Nueva escena"
                className="w-full rounded bg-[#1d2029] px-2 py-1 outline-none" />
              <input name="map" type="file" accept="image/png,image/jpeg,image/webp,image/gif" className="w-full text-xs" />
              <button disabled={busy} className={`${btn} w-full`}>{busy ? 'Un momento…' : 'Crear escena'}</button>
            </form>
          )}
          {error && <p role="alert" className="text-xs text-red-400">{error}</p>}
        </div>
      )}
    </div>
  );
}
