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

  const duplicate = async () => {
    setError(null);
    try {
      const copy = await api<{ id: string }>(`/tokens/${token.id}/duplicate`, { method: 'POST' });
      useLive.getState().select(copy.id);
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Error de conexión');
    }
  };

  const owners = members.filter((m) => m.role !== 'spectator');
  const field = 'w-full rounded bg-bg px-2 py-1 outline-none';

  return (
    <div className={`pointer-events-auto space-y-2 rounded-lg border bg-panel/95 p-3 text-sm ${token.visible ? 'border-edge' : 'border-arcane'} ${className}`}>
      <div className="font-title font-semibold">Token{!token.visible && <span className="text-arcane"> · oculto</span>}</div>
      <input key={token.id + token.name} defaultValue={token.name} maxLength={200} className={field}
        onBlur={(e) => { const v = e.target.value.trim(); if (v && v !== token.name) void patch({ name: v }); }} />
      <label className="block">
        <span className="text-xs text-muted">Dueño (puede moverlo)</span>
        <select className={field} value={token.ownerId ?? ''}
          onChange={(e) => void patch(e.target.value ? { ownerId: e.target.value } : { clearOwner: true })}>
          <option value="">Sin dueño (solo el máster)</option>
          {owners.map((m) => <option key={m.userId} value={m.userId}>{m.displayName} ({m.role === 'master' ? 'máster' : 'jugador'})</option>)}
        </select>
      </label>
      <label className="block">
        <span className="text-xs text-muted">Ficha vinculada (su dueño puede moverlo)</span>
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
      <div className="flex gap-2">
        <button className="flex-1 rounded bg-panel-2 py-1 hover:bg-edge" onClick={() => void duplicate()}
          title="Copia el token a su lado; si su ficha es de PNJ o monstruo, también la copia">Duplicar</button>
        <button className="flex-1 rounded bg-blood/80 py-1 hover:bg-blood" onClick={() => void remove()}>Borrar</button>
      </div>
      {error && <p role="alert" className="text-xs text-blood-soft">{error}</p>}
    </div>
  );
}
