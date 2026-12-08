import { useState } from 'react';
import { api, ApiError } from '../../shared/api/http';
import { useLive } from '../../shared/stores/liveStore';

/** Ficha del token seleccionado: dueño, bloqueo, visibilidad y borrado (solo máster). */
export function TokenPanel({ className = '' }: { className?: string }) {
  const role = useLive((s) => s.role);
  const token = useLive((s) => (s.selectedId ? s.tokens[s.selectedId] : undefined));
  const members = useLive((s) => s.members);
  const actors = useLive((s) => s.actors);
  const [error, setError] = useState<string | null>(null);

  if (role !== 'master' || !token) return null;

  const patch = async (body: Record<string, unknown>) => {
    setError(null);
    try {
      await api(`/tokens/${token.id}`, { method: 'PATCH', body: JSON.stringify(body) });
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Error de conexión');
    }
  };

  const remove = async () => {
    if (!confirm(`¿Borrar el token "${token.name}"?`)) return;
    setError(null);
    try {
      await api(`/tokens/${token.id}`, { method: 'DELETE' });
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Error de conexión');
    }
  };

  const owners = members.filter((m) => m.role !== 'spectator');
  const field = 'w-full rounded bg-[#1d2029] px-2 py-1 outline-none';

  return (
    <div className={`pointer-events-auto space-y-2 rounded-lg bg-black/70 p-3 text-sm ${className}`}>
      <div className="font-semibold">Token</div>
      <input key={token.id + token.name} defaultValue={token.name} maxLength={200} className={field}
        onBlur={(e) => { const v = e.target.value.trim(); if (v && v !== token.name) void patch({ name: v }); }} />
      <label className="block">
        <span className="text-xs text-white/60">Dueño (puede moverlo)</span>
        <select className={field} value={token.ownerId ?? ''}
          onChange={(e) => void patch(e.target.value ? { ownerId: e.target.value } : { clearOwner: true })}>
          <option value="">Sin dueño (solo el máster)</option>
          {owners.map((m) => <option key={m.userId} value={m.userId}>{m.displayName} ({m.role === 'master' ? 'máster' : 'jugador'})</option>)}
        </select>
      </label>
      <label className="block">
        <span className="text-xs text-white/60">Ficha vinculada (su dueño puede moverlo)</span>
        <select className={field} value={token.actorId ?? ''}
          onChange={(e) => void patch(e.target.value ? { actorId: e.target.value } : { clearActor: true })}>
          <option value="">Sin ficha</option>
          {Object.values(actors).map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}
        </select>
      </label>
      <label className="flex items-center gap-2">
        <input type="checkbox" checked={token.locked} onChange={(e) => void patch({ locked: e.target.checked })} />
        Bloqueado (solo el máster lo mueve)
      </label>
      <label className="flex items-center gap-2">
        <input type="checkbox" checked={token.visible} onChange={(e) => void patch({ visible: e.target.checked })} />
        Visible para los jugadores
      </label>
      <button className="w-full rounded bg-red-800 py-1 hover:bg-red-700" onClick={() => void remove()}>Borrar token</button>
      {error && <p role="alert" className="text-xs text-red-400">{error}</p>}
    </div>
  );
}
