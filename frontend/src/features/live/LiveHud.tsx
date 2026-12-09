import { useState } from 'react';
import { api, ApiError } from '../../shared/api/http';
import type { GameClient } from '../../shared/realtime/gameClient';
import { percentile, useLive } from '../../shared/stores/liveStore';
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
