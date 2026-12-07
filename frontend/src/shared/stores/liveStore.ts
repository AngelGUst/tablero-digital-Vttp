import { create } from 'zustand';

export type ConnState = 'IDLE' | 'CONNECTING' | 'SUBSCRIBING' | 'SYNCING' | 'LIVE' | 'DEGRADED' | 'CLOSED';

export interface LiveToken {
  id: string;
  name: string;
  x: number;
  y: number;
  width: number;
  height: number;
  color: string | null;
  visible: boolean;
  locked: boolean;
  ownerId: string | null;
  version: number;
}

export interface SceneDto {
  id: string;
  name: string;
  mapKey: string | null;
  width: number;
  height: number;
  gridSize: number;
  gridType: string;
  sortOrder: number;
}

export interface Member {
  userId: string;
  displayName: string;
  role: string;
}

export interface ServerEvent {
  type: string;
  eventId: string;
  seq?: number;
  by?: string;
  version?: number;
  ts?: string;
  tokenId?: string;
  x?: number;
  y?: number;
  token?: LiveToken;
  /** Canal por el que llegó (lo pone el cliente): el máster recibe tokens por dos canales. */
  _ch?: 'public' | 'dm';
  [k: string]: unknown;
}

export interface Snapshot {
  serverBootId: string;
  lastSeq: number;
  game: { id: string; name: string; role: string };
  activeSceneId: string | null;
  scenes: SceneDto[];
  scene: SceneDto | null;
  members: Member[];
  tokens: LiveToken[];
}

interface LiveState {
  conn: ConnState;
  role: string;
  selfId: string;
  sceneId: string | null;
  scene: SceneDto | null;
  scenes: SceneDto[];
  members: Member[];
  selectedId: string | null;
  tokens: Record<string, LiveToken>;
  maxSeq: number;
  bootId: string | null;
  attempts: number;
  /** Latencias en ms: remota = ahora - ts del servidor; eco = ida y vuelta de mi propio movimiento. */
  remoteLatency: number[];
  echoLatency: number[];
  select: (id: string | null) => void;
  setConn: (c: ConnState, attempts?: number) => void;
  init: (selfId: string, role: string) => void;
  loadSnapshot: (s: Snapshot) => void;
  apply: (ev: ServerEvent) => void;
  addRemoteLatency: (ms: number) => void;
  addEchoLatency: (ms: number) => void;
}

/** Tokens que el usuario está arrastrando ahora mismo: su eco se ignora (supresión de eco, contracts.md §7.1). */
export const dragging = new Set<string>();

const MAX_SAMPLES = 500;
const push = (arr: number[], v: number) => [...arr.slice(-(MAX_SAMPLES - 1)), v];

export const useLive = create<LiveState>((set, get) => ({
  conn: 'IDLE',
  role: 'player',
  selfId: '',
  sceneId: null,
  scene: null,
  scenes: [],
  members: [],
  selectedId: null,
  tokens: {},
  maxSeq: 0,
  bootId: null,
  attempts: 0,
  remoteLatency: [],
  echoLatency: [],
  select: (id) => set({ selectedId: id }),
  setConn: (conn, attempts) => set((s) => ({ conn, attempts: attempts ?? s.attempts })),
  init: (selfId, role) =>
    set({ selfId, role, conn: 'IDLE', tokens: {}, sceneId: null, scene: null, scenes: [], members: [], selectedId: null, maxSeq: 0, bootId: null, attempts: 0, remoteLatency: [], echoLatency: [] }),
  loadSnapshot: (snap) =>
    set((s) => {
      // Si el servidor se reinició, su contador de seq empezó de cero.
      const rebooted = s.bootId !== null && s.bootId !== snap.serverBootId;
      return {
        bootId: snap.serverBootId,
        maxSeq: rebooted ? snap.lastSeq : Math.max(s.maxSeq, snap.lastSeq),
        sceneId: snap.activeSceneId,
        scene: snap.scene,
        scenes: snap.scenes,
        members: snap.members,
        role: snap.game.role,
        tokens: Object.fromEntries(snap.tokens.map((t) => [t.id, t])),
      };
    }),
  apply: (ev) =>
    set((s) => {
      if (typeof ev.seq === 'number' && ev.seq > s.maxSeq) s = { ...s, maxSeq: ev.seq };
      switch (ev.type) {
        case 'TOKEN_MOVED':
        case 'TOKEN_MOVE_END': {
          const t = ev.tokenId ? s.tokens[ev.tokenId] : undefined;
          if (!t || ev.version === undefined || ev.version <= t.version) return { maxSeq: s.maxSeq }; // viejo o duplicado
          // Supresión de eco: mientras arrastro este token, mi posición local manda; solo anoto la versión.
          const mine = ev.by === get().selfId && dragging.has(t.id);
          const next = mine ? { ...t, version: ev.version } : { ...t, x: ev.x!, y: ev.y!, version: ev.version };
          return { maxSeq: s.maxSeq, tokens: { ...s.tokens, [t.id]: next } };
        }
        case 'TOKEN_CREATED':
        case 'TOKEN_UPDATED': {
          const t = ev.token;
          if (!t) return { maxSeq: s.maxSeq };
          const cur = s.tokens[t.id];
          if (cur && cur.version > t.version) return { maxSeq: s.maxSeq };
          return { maxSeq: s.maxSeq, tokens: { ...s.tokens, [t.id]: t } };
        }
        case 'TOKEN_DELETED': {
          const cur = ev.tokenId ? s.tokens[ev.tokenId] : undefined;
          if (!ev.tokenId || !cur) return { maxSeq: s.maxSeq };
          // El máster mantiene la unión de tokens públicos y ocultos, y recibe cada transición por dos canales
          // sin orden garantizado (§7.6): un DELETED del canal público solo borra un token visible, y uno del dm,
          // solo un token oculto. Así el orden de llegada no importa.
          if (get().role === 'master' && ev._ch && (ev._ch === 'public') !== cur.visible) return { maxSeq: s.maxSeq };
          const { [ev.tokenId]: _gone, ...rest } = s.tokens;
          return { maxSeq: s.maxSeq, tokens: rest, selectedId: s.selectedId === ev.tokenId ? null : s.selectedId };
        }
        case 'SCENE_ACTIVATED': {
          // El máster aplica solo la variante dm (trae todos los tokens); los demás, la pública (§5.1.2).
          const isMaster = get().role === 'master';
          if ((ev.audience === 'dm') !== isMaster) return { maxSeq: s.maxSeq };
          const scene = (ev.scene as SceneDto | null) ?? null;
          dragging.clear(); // se cancela cualquier arrastre en curso
          return {
            maxSeq: s.maxSeq,
            scene,
            sceneId: scene?.id ?? null,
            tokens: Object.fromEntries(((ev.tokens as LiveToken[]) ?? []).map((t) => [t.id, t])),
          };
        }
        case 'SCENES_CHANGED': {
          const scenes = (ev.scenes as SceneDto[]) ?? [];
          const activeId = (ev.activeSceneId as string | null) ?? null;
          return { maxSeq: s.maxSeq, scenes, scene: scenes.find((x) => x.id === activeId) ?? null };
        }
        default:
          return { maxSeq: s.maxSeq }; // contracts.md §7.17: ignorar tipos desconocidos
      }
    }),
  addRemoteLatency: (ms) => set((s) => ({ remoteLatency: push(s.remoteLatency, ms) })),
  addEchoLatency: (ms) => set((s) => ({ echoLatency: push(s.echoLatency, ms) })),
}));

export function percentile(values: number[], p: number): number {
  if (values.length === 0) return 0;
  const sorted = [...values].sort((a, b) => a - b);
  return sorted[Math.min(sorted.length - 1, Math.floor((p / 100) * sorted.length))];
}
