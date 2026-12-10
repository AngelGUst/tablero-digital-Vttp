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
  actorId: string | null;
  imageKey: string | null;
  conditions: string[];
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

export interface Roll {
  rollId: string;
  userId: string;
  userName: string;
  expression: string;
  /** Con ventaja/desventaja: {@code values} trae los dos d20 y {@code kept} el que cuenta. */
  result: { terms: { sides: number; values: number[]; kept?: number }[]; modifier: number; total: number; mode?: RollMode };
  visibility: 'public' | 'private' | 'gm';
  createdAt: string;
}

export type RollMode = 'advantage' | 'disadvantage';

export interface Hp {
  current: number;
  max: number;
  temp: number;
}

export interface ActorSummary {
  id: string;
  type: 'pc' | 'npc' | 'monster';
  name: string;
  imageKey: string | null;
  hp: Hp | null;
  ac: number | null;
  version: number;
  updatedAt: string;
}

export interface ActorFull extends ActorSummary {
  ownerId: string | null;
  dataSchemaVersion: number;
  data: Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any
  createdAt: string;
}

export interface InitiativeEntry {
  id: string;
  actorId: string | null;
  tokenId: string | null;
  name: string;
  /** null: aún sin tirar (fase de tiradas del combate). */
  value: number | null;
  orderIndex: number;
  /** El jugador que tira esta iniciativa; null si la tira el servidor o el máster. */
  rollerId: string | null;
}

/** Niebla de la escena activa. Casillas reveladas como "columna,fila" (contracts.md §7.18). */
export interface Fog {
  sceneId: string;
  enabled: boolean;
  cells: Set<string>;
}

interface FogDto { sceneId: string; enabled: boolean; cells: [number, number][] }

const fogFrom = (f: FogDto | null | undefined): Fog | null =>
  f ? { sceneId: f.sceneId, enabled: f.enabled, cells: new Set(f.cells.map(([c, r]) => `${c},${r}`)) } : null;

/** Aplica revelar/ocultar sobre una copia: primero oculta y luego revela (como el servidor). */
export function fogDiff(fog: Fog, reveal: [number, number][], hide: [number, number][], reset = false): Fog {
  const cells = reset ? new Set<string>() : new Set(fog.cells);
  for (const [c, r] of hide) cells.delete(`${c},${r}`);
  for (const [c, r] of reveal) cells.add(`${c},${r}`);
  return { ...fog, cells };
}

export interface Initiative {
  round: number | null;
  turnId: string | null;
  turnHidden: boolean;
  entries: InitiativeEntry[];
  /** rolling: esperando tiradas; active: en turnos; null: sin combate. */
  phase: 'rolling' | 'active' | null;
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
  initiative: Initiative | null;
  actors: ActorSummary[];
  actorsFull: ActorFull[];
  tokens: LiveToken[];
  presence: Member[];
  fog?: FogDto | null;
}

interface LiveState {
  conn: ConnState;
  role: string;
  selfId: string;
  sceneId: string | null;
  scene: SceneDto | null;
  scenes: SceneDto[];
  members: Member[];
  /** userId → conectado ahora (no se persiste; contracts.md §9). */
  online: Record<string, true>;
  selectedId: string | null;
  initiative: Initiative | null;
  actors: Record<string, ActorSummary>;
  actorsFull: Record<string, ActorFull>;
  openActorId: string | null;
  rolls: Roll[];
  lastError: { code: string; message: string } | null;
  /** Ventaja o desventaja para la próxima tirada de 1d20 (se gasta al tirar). */
  rollMode: RollMode | null;
  tokens: Record<string, LiveToken>;
  fog: Fog | null;
  /** Pintado local del máster, antes de que llegue el eco del servidor. */
  paintFog: (reveal: [number, number][], hide: [number, number][]) => void;
  maxSeq: number;
  bootId: string | null;
  attempts: number;
  /** Latencias en ms: remota = ahora - ts del servidor; eco = ida y vuelta de mi propio movimiento. */
  remoteLatency: number[];
  echoLatency: number[];
  select: (id: string | null) => void;
  setRollMode: (m: RollMode | null) => void;
  addRolls: (r: Roll[]) => void;
  setActorFull: (a: ActorFull) => void;
  openActor: (id: string | null) => void;
  setError: (e: { code: string; message: string } | null) => void;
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
  online: {},
  selectedId: null,
  initiative: null,
  actors: {},
  actorsFull: {},
  openActorId: null,
  rolls: [],
  lastError: null,
  rollMode: null,
  tokens: {},
  fog: null,
  paintFog: (reveal, hide) => set((s) => (s.fog ? { fog: fogDiff(s.fog, reveal, hide) } : {})),
  maxSeq: 0,
  bootId: null,
  attempts: 0,
  remoteLatency: [],
  echoLatency: [],
  select: (id) => set({ selectedId: id }),
  setRollMode: (rollMode) => set({ rollMode }),
  openActor: (id) => set({ openActorId: id }),
  setActorFull: (a) =>
    set((s) => {
      const cur = s.actorsFull[a.id];
      if (cur && cur.version > a.version) return {}; // llegó una respuesta vieja
      return { actorsFull: { ...s.actorsFull, [a.id]: a }, actors: { ...s.actors, [a.id]: a } };
    }),
  // Idempotente por rollId y ordenado por fecha: el cliente no confía en el orden de llegada (§7.11).
  addRolls: (incoming) =>
    set((s) => {
      const byId = new Map(s.rolls.map((r) => [r.rollId, r]));
      for (const r of incoming) byId.set(r.rollId, r);
      const rolls = [...byId.values()].sort((a, b) => b.createdAt.localeCompare(a.createdAt)).slice(0, 50);
      return { rolls };
    }),
  setError: (lastError) => set({ lastError }),
  setConn: (conn, attempts) => set((s) => ({ conn, attempts: attempts ?? s.attempts })),
  init: (selfId, role) =>
    set({ selfId, role, conn: 'IDLE', tokens: {}, fog: null, sceneId: null, scene: null, scenes: [], members: [], online: {}, selectedId: null, initiative: null, actors: {}, actorsFull: {}, openActorId: null, rolls: [], lastError: null, maxSeq: 0, bootId: null, attempts: 0, remoteLatency: [], echoLatency: [] }),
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
        online: Object.fromEntries(snap.presence.map((m) => [m.userId, true as const])),
        initiative: snap.initiative,
        actors: Object.fromEntries(snap.actors.map((a) => [a.id, a])),
        actorsFull: Object.fromEntries(snap.actorsFull.map((a) => [a.id, a])),
        role: snap.game.role,
        tokens: Object.fromEntries(snap.tokens.map((t) => [t.id, t])),
        fog: fogFrom(snap.fog),
      };
    }),
  apply: (ev) =>
    set((s) => {
      if (typeof ev.seq === 'number' && ev.seq > s.maxSeq) s = { ...s, maxSeq: ev.seq };
      switch (ev.type) {
        case 'PRESENCE_JOINED': {
          const m = ev.member as Member | undefined;
          if (!m) return { maxSeq: s.maxSeq };
          // Quien se unió a la partida después del snapshot aún no está en la lista de miembros.
          const members = s.members.some((x) => x.userId === m.userId) ? s.members : [...s.members, m];
          return { maxSeq: s.maxSeq, members, online: { ...s.online, [m.userId]: true } };
        }
        case 'PRESENCE_LEFT': {
          const { [ev.userId as string]: _off, ...online } = s.online;
          return { maxSeq: s.maxSeq, online };
        }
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
        case 'ACTOR_UPDATED': {
          // Variante dual (§5.1.2): el máster aplica la dm (resumen + ficha completa); los demás, la pública (solo resumen).
          if ((ev.audience === 'dm') !== (get().role === 'master')) return { maxSeq: s.maxSeq };
          const summary = ev.summary as ActorSummary | undefined;
          if (!summary) return { maxSeq: s.maxSeq };
          const cur = s.actors[summary.id];
          if (cur && cur.version > summary.version) return { maxSeq: s.maxSeq };
          const full = ev.full as ActorFull | undefined;
          return {
            maxSeq: s.maxSeq,
            actors: { ...s.actors, [summary.id]: summary },
            ...(full ? { actorsFull: { ...s.actorsFull, [full.id]: full } } : {}),
          };
        }
        case 'ACTOR_DELETED': {
          const id = ev.actorId as string | undefined;
          if (!id) return { maxSeq: s.maxSeq };
          const { [id]: _a, ...actors } = s.actors;
          const { [id]: _f, ...actorsFull } = s.actorsFull;
          return { maxSeq: s.maxSeq, actors, actorsFull, openActorId: s.openActorId === id ? null : s.openActorId };
        }
        case 'INITIATIVE_UPDATED': {
          // Variante dual (§5.1.2): el máster aplica solo la dm; los demás, la pública.
          if ((ev.audience === 'dm') !== (get().role === 'master')) return { maxSeq: s.maxSeq };
          return {
            maxSeq: s.maxSeq,
            initiative: {
              round: (ev.round as number | null) ?? null,
              turnId: (ev.turnId as string | null) ?? null,
              turnHidden: Boolean(ev.turnHidden),
              entries: (ev.entries as InitiativeEntry[]) ?? [],
              phase: (ev.phase as Initiative['phase']) ?? null,
            },
          };
        }
        case 'INITIATIVE_TURN_CHANGED': {
          if ((ev.audience === 'dm') !== (get().role === 'master')) return { maxSeq: s.maxSeq };
          const cur: Initiative = s.initiative ?? { round: null, turnId: null, turnHidden: false, entries: [], phase: null };
          return {
            maxSeq: s.maxSeq,
            initiative: { ...cur, round: (ev.round as number | null) ?? null, turnId: (ev.turnId as string | null) ?? null, turnHidden: Boolean(ev.turnHidden) },
          };
        }
        case 'DICE_ROLLED': {
          const roll = ev.roll as Roll | undefined;
          if (!roll) return { maxSeq: s.maxSeq };
          const byId = new Map(s.rolls.map((r) => [r.rollId, r]));
          byId.set(roll.rollId, roll);
          const rolls = [...byId.values()].sort((a, b) => b.createdAt.localeCompare(a.createdAt)).slice(0, 50);
          return { maxSeq: s.maxSeq, rolls };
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
            fog: fogFrom(ev.fog as FogDto | null),
          };
        }
        case 'FOG_UPDATED': {
          if (!s.fog || ev.sceneId !== s.fog.sceneId) return { maxSeq: s.maxSeq };
          const next = fogDiff(s.fog, (ev.reveal as [number, number][]) ?? [], (ev.hide as [number, number][]) ?? [], Boolean(ev.reset));
          return { maxSeq: s.maxSeq, fog: { ...next, enabled: Boolean(ev.enabled) } };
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
