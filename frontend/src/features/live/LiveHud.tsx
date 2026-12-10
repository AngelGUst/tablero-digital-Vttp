import { CombatButton } from './Combat';
import { useState, type ReactNode } from 'react';
import { api, ApiError } from '../../shared/api/http';
import type { GameClient } from '../../shared/realtime/gameClient';
import { percentile, useLive } from '../../shared/stores/liveStore';
import { usePointers, type Tool } from '../../shared/stores/pointerStore';
import { PresenceBadge } from './PresenceBadge';
import { patchFog } from './FogLayer';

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
  ['fog', '🌫', 'Niebla', 'Revelar u ocultar zonas del mapa (F; Mayús invierte el pincel)'],
];

/** Herramientas del mapa. El espectador solo mide en local: no puede compartir ni señalar. */
function MapTools({ canPoint, master }: { canPoint: boolean; master: boolean }) {
  const tool = usePointers((s) => s.tool);
  const share = usePointers((s) => s.shareRuler);
  const { setTool, setShareRuler } = usePointers.getState();
  return (
    <div className="flex items-center gap-1" role="toolbar" aria-label="Herramientas del mapa">
      {TOOLS.filter(([k]) => (canPoint || k !== 'ping') && (master || k !== 'fog')).map(([k, icon, label, title]) => (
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
      {tool === 'fog' && master && <FogControls />}
    </div>
  );
}

/** Pincel de niebla del máster: activar, revelar/ocultar, tamaño y cubrir todo. */
function FogControls() {
  const fog = useLive((s) => s.fog);
  const mode = usePointers((s) => s.fogMode);
  const brush = usePointers((s) => s.fogBrush);
  const { setFogMode, setFogBrush } = usePointers.getState();
  if (!fog) return <span className="px-1 text-xs text-muted">Sin escena activa</span>;
  const seg = (on: boolean) => `rounded px-2 py-1 text-xs font-medium ${on ? 'bg-edge ring-1 ring-arcane' : 'bg-panel-2 hover:bg-edge'}`;
  const fail = (e: unknown) => useLive.getState().setError({ code: 'FOG', message: e instanceof ApiError ? e.message : 'No se pudo guardar la niebla.' });
  return (
    <div className="flex flex-wrap items-center gap-1 border-l border-edge pl-2">
      <label className="flex items-center gap-1 text-xs" title="Con la niebla activa, los jugadores solo ven las casillas reveladas">
        <input type="checkbox" className="accent-arcane" checked={fog.enabled}
          onChange={(e) => void patchFog(fog.sceneId, { enabled: e.target.checked }).catch(fail)} />
        Activa
      </label>
      <button className={seg(mode === 'reveal')} aria-pressed={mode === 'reveal'} onClick={() => setFogMode('reveal')}>Revelar</button>
      <button className={seg(mode === 'hide')} aria-pressed={mode === 'hide'} onClick={() => setFogMode('hide')}>Ocultar</button>
      {[1, 3, 5].map((n) => (
        <button key={n} className={seg(brush === n)} aria-pressed={brush === n} title={`Pincel de ${n}×${n} casillas`}
          onClick={() => setFogBrush(n)}>{n}×{n}</button>
      ))}
      <button className="rounded bg-panel-2 px-2 py-1 text-xs hover:bg-edge"
        onClick={() => { if (confirm('¿Cubrir todo el mapa con niebla?')) void patchFog(fog.sceneId, { hideAll: true }).catch(fail); }}>
        Cubrir todo
      </button>
    </div>
  );
}

export function LiveHud({ gameId, client, compact, below }: { gameId: string; client: GameClient; compact: boolean; below?: ReactNode }) {
  const conn = useLive((s) => s.conn);
  const role = useLive((s) => s.role);
  const attempts = useLive((s) => s.attempts);
  const maxSeq = useLive((s) => s.maxSeq);
  const remote = useLive((s) => s.remoteLatency);
  const echo = useLive((s) => s.echoLatency);
  const count = useLive((s) => Object.keys(s.tokens).length);
  const sceneName = useLive((s) => s.scene?.name ?? null);
  const [error, setError] = useState<string | null>(null);
  // Los fallos de la niebla se ven aquí, junto a la herramienta (el resto de errores de tiempo real, en los dados).
  const fogError = useLive((s) => (s.lastError?.code === 'FOG' ? s.lastError.message : null));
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
      <div className="flex flex-col items-start gap-2">
      {/* En escritorio no debe meterse bajo los paneles de la derecha (w-64 + márgenes): mejor que salte de línea. */}
      <div className={`pointer-events-auto flex flex-wrap items-center gap-2 self-start rounded-lg border border-edge bg-panel/90 p-2 ${compact ? '' : 'max-w-[calc(100%-17.5rem)]'}`}>
        <span className={`rounded px-2 py-1 font-mono text-sm ${COLOR[conn] ?? 'bg-warn text-bg'}`}>{conn}</span>
        <span className="text-sm">{compact ? sceneName ?? 'sin escena' : `${role} · ${sceneName ?? 'sin escena'} · ${count} tokens${DEV ? ` · seq ${maxSeq}` : ''}`}</span>
        <PresenceBadge />
        {conn === 'DEGRADED' && (
          <span className="text-sm text-blood-soft">
            Sin conexión (intento {attempts}).{' '}
            {attempts > 5 && <button className="underline" onClick={() => client.retry()}>Reintentar</button>}
          </span>
        )}
        <MapTools canPoint={role !== 'spectator'} master={role === 'master'} />
        {role === 'master' && <button className={btn} onClick={() => void addToken()}>+ Token</button>}
        {role === 'master' && <CombatButton gameId={gameId} className={btn} />}
        {DEV && !compact && <button className={btn} onClick={() => client.simulateDrop()}>Simular caída</button>}
      </div>
      {fogError && <p className="pointer-events-auto self-start rounded bg-panel/95 px-2 py-1 text-sm text-blood-soft">{fogError}</p>}
      {error && <p className="pointer-events-auto self-start rounded bg-panel/95 px-2 py-1 text-sm text-blood-soft">{error}</p>}
      {/* Lo que va debajo de la barra (la iniciativa en escritorio): así nunca la tapa, aunque la barra ocupe dos filas. */}
      {below && <div className="pointer-events-auto">{below}</div>}
      </div>
      {DEV && !compact && (
        <div className="pointer-events-auto self-start rounded-lg border border-edge bg-panel/90 p-2 text-xs">
          <Stats label="Remoto (otro → yo)" v={remote} />
          <Stats label="Eco (yo → servidor → yo)" v={echo} />
        </div>
      )}
    </div>
  );
}
