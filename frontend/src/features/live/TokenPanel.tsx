import { useState } from 'react';
import { api, ApiError } from '../../shared/api/http';
import { useLive } from '../../shared/stores/liveStore';
import { CONDITIONS } from './conditions';
import { HpControls } from './HpControls';

const SIZES = [[1, 'Mediano'], [2, 'Grande'], [3, 'Enorme'], [4, 'Gargantuesco']] as const;

/** Ficha del token seleccionado: dueño, tamaño, imagen, condiciones, bloqueo, visibilidad y borrado (solo máster). */
export function TokenPanel({ gameId, className = '' }: { gameId: string; className?: string }) {
  const role = useLive((s) => s.role);
  const token = useLive((s) => (s.selectedId ? s.tokens[s.selectedId] : undefined));
  const members = useLive((s) => s.members);
  const actors = useLive((s) => s.actors);
  const linked = useLive((s) => (s.selectedId && s.tokens[s.selectedId]?.actorId ? s.actorsFull[s.tokens[s.selectedId].actorId!] : undefined));
  const grid = useLive((s) => s.scene?.gridSize ?? 70);
  const [error, setError] = useState<string | null>(null);
  const [uploading, setUploading] = useState(false);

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

  const uploadImage = async (file: File | undefined) => {
    if (!file) return;
    setError(null);
    setUploading(true);
    try {
      const up = new FormData();
      up.set('kind', 'token');
      up.set('file', file);
      const { key } = await api<{ key: string }>(`/games/${gameId}/files`, { method: 'POST', body: up });
      await patch({ imageKey: key });
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Error de conexión');
    } finally {
      setUploading(false);
    }
  };

  const toggleCondition = (c: string) =>
    void patch({ conditions: token.conditions.includes(c) ? token.conditions.filter((x) => x !== c) : [...token.conditions, c] });

  const cells = Math.round(token.width / grid);
  const owners = members.filter((m) => m.role !== 'spectator');
  const field = 'w-full rounded bg-bg px-2 py-1 outline-none';

  return (
    <div className={`pointer-events-auto space-y-2 rounded-lg border bg-panel/95 p-3 text-sm ${token.visible ? 'border-edge' : 'border-arcane'} ${className}`}>
      <div className="font-title font-semibold">Token{!token.visible && <span className="text-arcane"> · oculto</span>}</div>
      <input key={token.id + token.name} defaultValue={token.name} maxLength={200} className={field}
        onBlur={(e) => { const v = e.target.value.trim(); if (v && v !== token.name) void patch({ name: v }); }} />
      {linked && <HpControls key={linked.id} actor={linked} />}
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
      <div>
        <span className="text-xs text-muted">Tamaño</span>
        <div className="mt-1 grid grid-cols-4 gap-1">
          {SIZES.map(([n, label]) => (
            <button key={n} title={label} aria-pressed={cells === n}
              className={`rounded py-1 text-xs ${cells === n ? 'bg-edge ring-1 ring-gold' : 'bg-panel-2 hover:bg-edge'}`}
              onClick={() => void patch({ width: n * grid, height: n * grid })}>{n}×{n}</button>
          ))}
        </div>
      </div>
      <div className="flex items-center gap-2">
        <label className={`flex-1 cursor-pointer rounded bg-panel-2 py-1 text-center text-xs hover:bg-edge ${uploading ? 'opacity-50' : ''}`}>
          {uploading ? 'Subiendo…' : token.imageKey ? 'Cambiar imagen' : 'Poner imagen'}
          <input type="file" accept="image/png,image/jpeg,image/webp" className="hidden" disabled={uploading}
            onChange={(e) => { void uploadImage(e.target.files?.[0]); e.target.value = ''; }} />
        </label>
        {token.imageKey && (
          <button className="rounded bg-panel-2 px-2 py-1 text-xs hover:bg-edge" onClick={() => void patch({ clearImage: true })}>Quitar</button>
        )}
      </div>
      <details>
        <summary className="cursor-pointer text-xs text-muted">
          Condiciones {token.conditions.length > 0 && `(${token.conditions.map((c) => CONDITIONS[c]?.icon).join('')})`}
        </summary>
        <div className="mt-1 grid grid-cols-2 gap-1">
          {Object.entries(CONDITIONS).map(([k, c]) => (
            <button key={k} aria-pressed={token.conditions.includes(k)} onClick={() => toggleCondition(k)}
              className={`truncate rounded px-1 py-0.5 text-left text-xs ${token.conditions.includes(k) ? 'bg-warn/30 ring-1 ring-warn' : 'bg-panel-2 hover:bg-edge'}`}>
              {c.icon} {c.label}
            </button>
          ))}
        </div>
      </details>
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
