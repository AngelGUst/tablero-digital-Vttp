import { useState } from 'react';
import { api, ApiError } from '../../shared/api/http';
import type { GameClient } from '../../shared/realtime/gameClient';
import { percentile, useLive } from '../../shared/stores/liveStore';
import { usePointers, type Tool } from '../../shared/stores/pointerStore';
import { PresenceBadge } from './PresenceBadge';

/** Herramientas de diagnóstico: solo con ?dev en la URL. */
const DEV = new URLSearchParams(window.location.search).has('dev');

const COLOR: Record<string, string> = {
  LIVE: 'bg-heal text-bg', DEGRADED: 'bg-blood', IDLE: 'bg-edge', CLOSED: 'bg-edge',
};

function Stats({ label, v }: { label: string; v: number[] }) {
  if (v.length === 0) return <div>{label}: —</div>;
  return (
    <div className="font-mono">
      {label}: p50 {percentile(v, 50).toFixed(0)} · p95 {percentile(v, 95).toFixed(0)} · máx {Math.max(...v).toFixed(0)} ms
      <span className="text-muted"> (n={v.length})</span>
    </div>
  );
}

const TOOLS: [Tool, string, string, string][] = [
  ['select', '✋', 'Mover', 'Seleccionar y mover (Esc)'],
  ['ruler', '📏', 'Regla', 'Medir distancias: arrastra sobre el mapa (R)'],
  ['ping', '📍', 'Señalar', 'Señalar un punto a la mesa (P, o Alt+clic)'],
];

/** Herramientas del mapa. El espectador solo mide en local: no puede compartir ni señalar. */
function MapTools({ canPoint }: { canPoint: boolean }) {
  const tool = usePointers((s) => s.tool);
  const share = usePointers((s) => s.shareRuler);
  const { setTool, setShareRuler } = usePointers.getState();
  return (
    <div className="flex items-center gap-1" role="toolbar" aria-label="Herramientas del mapa">
      {TOOLS.filter(([k]) => canPoint || k !== 'ping').map(([k, icon, label, title]) => (
        <button key={k} title={title} aria-pressed={tool === k} onClick={() => setTool(k)}
          className={`rounded px-2 py-2 text-sm font-medium ${tool === k ? 'bg-edge ring-1 ring-gold' : 'bg-panel-2 hover:bg-edge'}`}>
          <span aria-hidden>{icon}</span> <span className="max-sm:sr-only">{label}</span>
        </button>
      ))}
      {tool === 'ruler' && canPoint && (
        <label className="flex items-center gap-1 px-1 text-xs text-muted" title="Los demás ven tu regla mientras mides">
          <input type="checkbox" checked={share} onChange={(e) => setShareRuler(e.target.checked)} className="accent-gold" />
          Compartir
        </label>
      )}
    </div>
  );
}

export function LiveHud({ gameId, client, compact }: { gameId: string; client: GameClient; compact: boolean }) {
  const conn = useLive((s) => s.conn);
  const role = useLive((s) => s.role);
  const attempts = useLive((s) => s.attempts);
  const maxSeq = useLive((s) => s.maxSeq);
  const remote = useLive((s) => s.remoteLatency);
  const echo = useLive((s) => s.echoLatency);
  const count = useLive((s) => Object.keys(s.tokens).length);
  const sceneName = useLive((s) => s.scene?.name ?? null);
  const [error, setError] = useState<string | null>(null);
  const btn = 'rounded bg-panel-2 px-3 py-2 text-sm font-medium hover:bg-edge';

  async function addToken() {
    setError(null);
    try {
      const n = count + 1;
      await api(`/games/${gameId}/tokens`, {
        method: 'POST',
        body: JSON.stringify({ name: `T${n}`, x: (n % 10) * 70, y: Math.floor(n / 10) * 70 + 70, color: '#4F86E0' }),
      });
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Error');
    }
  }

  return (
    <div className="pointer-events-none absolute inset-0 flex flex-col justify-between p-3 pt-14">
      <div className="pointer-events-auto flex flex-wrap items-center gap-2 self-start rounded-lg border border-edge bg-panel/90 p-2">
        <span className={`rounded px-2 py-1 font-mono text-sm ${COLOR[conn] ?? 'bg-warn text-bg'}`}>{conn}</span>
        <span className="text-sm">{compact ? sceneName ?? 'sin escena' : `${role} · ${sceneName ?? 'sin escena'} · ${count} tokens${DEV ? ` · seq ${maxSeq}` : ''}`}</span>
        <PresenceBadge />
        {conn === 'DEGRADED' && (
          <span className="text-sm text-blood-soft">
            Sin conexión (intento {attempts}).{' '}
            {attempts > 5 && <button className="underline" onClick={() => client.retry()}>Reintentar</button>}
          </span>
        )}
        <MapTools canPoint={role !== 'spectator'} />
        {role === 'master' && <button className={btn} onClick={() => void addToken()}>+ Token</button>}
        {DEV && !compact && <button className={btn} onClick={() => client.simulateDrop()}>Simular caída</button>}
      </div>
      {error && <p className="pointer-events-auto self-start rounded bg-panel/95 px-2 py-1 text-sm text-blood-soft">{error}</p>}
      {DEV && !compact && (
        <div className="pointer-events-auto self-start rounded-lg border border-edge bg-panel/90 p-2 text-xs">
          <Stats label="Remoto (otro → yo)" v={remote} />
          <Stats label="Eco (yo → servidor → yo)" v={echo} />
        </div>
      )}
    </div>
  );
}
