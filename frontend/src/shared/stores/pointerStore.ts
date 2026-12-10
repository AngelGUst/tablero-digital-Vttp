import { create } from 'zustand';
import type { ServerEvent } from './liveStore';

/** Herramienta activa sobre el mapa: seleccionar/mover, medir con la regla o señalar con un ping. */
export type Tool = 'select' | 'ruler' | 'ping' | 'fog';
export type FogMode = 'reveal' | 'hide';

export interface Segment { fromX: number; fromY: number; toX: number; toY: number }
export interface Ping { id: string; by: string; x: number; y: number }

const PING_MS = 2200;
/** Una regla remota que deja de actualizarse (p. ej. su dueño se desconectó) se borra sola. */
const RULER_STALE_MS = 6000;

interface PointerState {
  tool: Tool;
  /** Compartir mi regla con la mesa. El máster empieza sin compartir para no delatar tokens ocultos; el espectador no puede. */
  shareRuler: boolean;
  /** Mi regla, en coordenadas del mapa (local; se envía si shareRuler). */
  mine: Segment | null;
  /** Reglas de los demás, por userId. */
  rulers: Record<string, Segment & { at: number }>;
  pings: Ping[];
  /** Pincel de niebla del máster: revelar u ocultar, y lado del pincel en casillas (1, 3 o 5). */
  fogMode: FogMode;
  fogBrush: number;
  setFogMode: (m: FogMode) => void;
  setFogBrush: (n: number) => void;
  setTool: (t: Tool) => void;
  setShareRuler: (v: boolean) => void;
  setMine: (s: Segment | null) => void;
  reset: (role: string) => void;
  /** Aplica POINTER_PING / POINTER_RULER de la escena visible. Efímeros: sin seq ni buffer. */
  apply: (ev: ServerEvent, sceneId: string | null, selfId: string) => void;
}

const timers = new Map<string, ReturnType<typeof setTimeout>>();

export const usePointers = create<PointerState>((set, get) => ({
  tool: 'select',
  shareRuler: true,
  mine: null,
  rulers: {},
  pings: [],
  fogMode: 'reveal',
  fogBrush: 1,
  setFogMode: (fogMode) => set({ fogMode }),
  setFogBrush: (fogBrush) => set({ fogBrush }),
  setTool: (tool) => set({ tool, mine: null }),
  setShareRuler: (shareRuler) => set({ shareRuler }),
  setMine: (mine) => set({ mine }),
  reset: (role) => {
    for (const t of timers.values()) clearTimeout(t);
    timers.clear();
    set({ tool: 'select', shareRuler: role === 'player', mine: null, rulers: {}, pings: [] });
  },
  apply: (ev, sceneId, selfId) => {
    if (!ev.by || ev.sceneId !== sceneId) return;
    const by = ev.by;
    if (ev.type === 'POINTER_PING') {
      const ping: Ping = { id: ev.eventId, by, x: Number(ev.x), y: Number(ev.y) };
      if (!Number.isFinite(ping.x) || !Number.isFinite(ping.y)) return;
      set((s) => ({ pings: [...s.pings.slice(-19), ping] }));
      timers.set(ping.id, setTimeout(() => {
        timers.delete(ping.id);
        set((s) => ({ pings: s.pings.filter((p) => p.id !== ping.id) }));
      }, PING_MS));
    } else if (ev.type === 'POINTER_RULER') {
      if (by === selfId) return; // la mía ya se dibuja en local
      const key = `ruler:${by}`;
      const old = timers.get(key);
      if (old) clearTimeout(old);
      if (ev.cleared) {
        timers.delete(key);
        const { [by]: _gone, ...rulers } = get().rulers;
        set({ rulers });
        return;
      }
      const seg = { fromX: Number(ev.fromX), fromY: Number(ev.fromY), toX: Number(ev.toX), toY: Number(ev.toY) };
      if (![seg.fromX, seg.fromY, seg.toX, seg.toY].every(Number.isFinite)) return;
      set((s) => ({ rulers: { ...s.rulers, [by]: { ...seg, at: Date.now() } } }));
      timers.set(key, setTimeout(() => {
        timers.delete(key);
        const { [by]: _gone, ...rulers } = get().rulers;
        set({ rulers });
      }, RULER_STALE_MS));
    }
  },
}));

/** Casillas entre dos puntos con la regla de 5e simple: la diagonal cuenta como 1 (distancia de Chebyshev). */
export function measure(seg: Segment, grid: number): { cells: number; feet: number } {
  const cx = (v: number) => Math.floor(v / grid);
  const cells = Math.max(Math.abs(cx(seg.toX) - cx(seg.fromX)), Math.abs(cx(seg.toY) - cx(seg.fromY)));
  return { cells, feet: cells * 5 };
}
