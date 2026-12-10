import { Client, type IMessage, type StompSubscription } from '@stomp/stompjs';
import { api, freshAccessToken } from '../api/http';
import { useLive, type ActorFull, type Roll, type ServerEvent, type Snapshot } from '../stores/liveStore';
import { usePointers, type Segment } from '../stores/pointerStore';

const BACKOFF_MS = [1000, 2000, 4000, 8000, 16000, 30000];
const MAX_AUTO_ATTEMPTS = 5;
const MAX_BUFFER = 1000;

/**
 * Cliente de tiempo real de una partida (contracts.md §2, §8).
 * IDLE → CONNECTING → SUBSCRIBING → SYNCING → LIVE; ante cualquier fallo → DEGRADED y reintento con backoff.
 */
export class GameClient {
  private stomp: Client | null = null;
  private subs: StompSubscription[] = [];
  private seen = new Set<string>();
  private buffer: ServerEvent[] = [];
  private timer: ReturnType<typeof setTimeout> | null = null;
  private closed = false;
  /** Número del intento de conexión vigente: uno anterior que siga a medias se descarta. */
  private attempt = 0;
  private failures = 0;
  private lastSentAt = new Map<string, number>();
  private lastThrottle = 0;
  private lastRuler = 0;
  private rulerTimer: ReturnType<typeof setTimeout> | null = null;
  /** Las herramientas del mapa se reinician una vez por partida, al conocer el rol (no en cada reconexión). */
  private pointersReady = false;

  constructor(private gameId: string) {}

  start() {
    this.closed = false;
    this.pointersReady = false;
    void this.connect();
  }

  stop() {
    this.closed = true;
    if (this.timer) clearTimeout(this.timer);
    this.teardown();
    useLive.getState().setConn('CLOSED');
  }

  /** Reintento manual (tras agotar los automáticos). */
  retry() {
    this.failures = 0;
    if (this.timer) clearTimeout(this.timer);
    void this.connect();
  }

  /** Solo para la prueba de resincronización: corta la conexión sin cerrar STOMP limpiamente. */
  simulateDrop() {
    void this.stomp?.forceDisconnect();
  }

  // ---------- conexión ----------

  private async connect() {
    if (this.closed) return;
    const attempt = ++this.attempt;
    const live = useLive.getState();
    live.setConn('CONNECTING', this.failures);
    this.teardown();
    this.seen.clear();
    this.buffer = [];
    try {
      const token = await freshAccessToken();
      // El rol decide si se suscribe a /dm; hay que conocerlo antes de abrir el canal.
      const game = await api<{ role: string }>(`/games/${this.gameId}`);
      // StrictMode (start/stop/start) o un reintento pueden haber lanzado otro intento mientras esperábamos.
      if (this.closed || attempt !== this.attempt) return;
      useLive.setState({ role: game.role });
      if (!this.pointersReady) {
        usePointers.getState().reset(game.role);
        this.pointersReady = true;
      }

      const proto = location.protocol === 'https:' ? 'wss' : 'ws';
      const client = new Client({
        brokerURL: `${proto}://${location.host}/ws`,
        connectHeaders: { Authorization: `Bearer ${token}`, 'X-VTT-Protocol': '1' },
        heartbeatIncoming: 10_000,
        heartbeatOutgoing: 10_000,
        reconnectDelay: 0, // el backoff lo gestionamos nosotros
        onConnect: () => void this.onConnected(game.role),
        onStompError: () => this.degrade(),
        onWebSocketClose: () => this.degrade(),
        onWebSocketError: () => this.degrade(),
      });
      this.stomp = client;
      client.activate();
    } catch {
      if (attempt === this.attempt) this.degrade();
    }
  }

  private async onConnected(role: string) {
    const attempt = this.attempt;
    const live = useLive.getState();
    live.setConn('SUBSCRIBING');
    const base = `/topic/games/${this.gameId}`;
    const handler = (m: IMessage) => {
      const ev = JSON.parse(m.body) as ServerEvent;
      ev._ch = m.headers.destination?.endsWith('/dm') ? 'dm' : 'public';
      this.onEvent(ev);
    };
    const channels = ['tokens', 'initiative', 'dice', 'scene', 'actors', 'presence', ...(role === 'master' ? ['dm'] : [])];
    this.subs = channels.map((c) => this.stomp!.subscribe(`${base}/${c}`, handler));
    // Colas personales: sin seq ni buffer. Las tiradas son idempotentes por rollId.
    this.subs.push(this.stomp!.subscribe('/user/queue/errors', (m) => {
      const e = JSON.parse(m.body) as { code: string; message: string };
      useLive.getState().setError({ code: e.code, message: e.message });
    }));
    this.subs.push(this.stomp!.subscribe(`/user/queue/games/${this.gameId}/dice`, (m) =>
      useLive.getState().apply(JSON.parse(m.body) as ServerEvent)));
    // Ping y regla: efímeros, sin seq (§6.5). Lo que llegue antes de estar LIVE se pierde, y da igual.
    this.subs.push(this.stomp!.subscribe(`${base}/pointers`, (m) => {
      const live = useLive.getState();
      if (live.conn !== 'LIVE') return;
      usePointers.getState().apply(JSON.parse(m.body) as ServerEvent, live.sceneId, live.selfId);
    }));

    // Suscribirse ANTES del snapshot para no perder eventos de la ventana; se bufferean.
    live.setConn('SYNCING');
    try {
      const snapshot = await api<Snapshot>(`/games/${this.gameId}/state`);
      if (this.closed || attempt !== this.attempt) return;
      useLive.getState().loadSnapshot(snapshot);
      this.buffer.sort((a, b) => (a.seq ?? 0) - (b.seq ?? 0));
      for (const ev of this.buffer) if ((ev.seq ?? 0) > snapshot.lastSeq) useLive.getState().apply(ev);
      this.buffer = [];
      this.failures = 0;
      useLive.getState().setConn('LIVE', 0);
      // El historial de dados no va en el snapshot (§8.2): se pide aparte, ya filtrado por visibilidad.
      void api<Roll[]>(`/games/${this.gameId}/dice?limit=50`).then((r) => useLive.getState().addRolls(r)).catch(() => {});
    } catch {
      if (attempt === this.attempt) this.degrade();
    }
  }

  private onEvent(ev: ServerEvent) {
    if (ev.eventId) {
      if (this.seen.has(ev.eventId)) return;
      this.seen.add(ev.eventId);
      if (this.seen.size > 5000) this.seen = new Set([...this.seen].slice(-2500));
    }
    const live = useLive.getState();
    if (live.conn === 'LIVE') {
      this.measure(ev);
      live.apply(ev);
      this.refetchOwnSheet(ev);
    } else {
      this.buffer.push(ev);
      if (this.buffer.length > MAX_BUFFER) this.degrade(); // contracts.md §8.3: demasiado buffer → repetir
    }
  }

  /** Un jugador solo recibe el resumen de su ficha: si cambió desde otra pestaña, se vuelve a pedir completa (§7.12). */
  private refetchOwnSheet(ev: ServerEvent) {
    if (ev.type !== 'ACTOR_UPDATED' || useLive.getState().role === 'master') return;
    const id = ev.actorId as string;
    const mine = useLive.getState().actorsFull[id];
    const version = (ev.summary as { version?: number } | undefined)?.version ?? 0;
    if (mine && mine.version < version) {
      void api<ActorFull>(`/actors/${id}`).then((a) => useLive.getState().setActorFull(a)).catch(() => {});
    }
  }

  private measure(ev: ServerEvent) {
    if (ev.type !== 'TOKEN_MOVED' && ev.type !== 'TOKEN_MOVE_END') return;
    const live = useLive.getState();
    if (ev.by === live.selfId) {
      const sent = ev.tokenId ? this.lastSentAt.get(ev.tokenId) : undefined;
      if (sent !== undefined) {
        live.addEchoLatency(performance.now() - sent);
        this.lastSentAt.delete(ev.tokenId!);
      }
    } else if (ev.ts) {
      // Mismo equipo en la prueba de dos pestañas: el reloj del servidor y el del navegador coinciden.
      live.addRemoteLatency(Math.max(0, Date.now() - Date.parse(ev.ts)));
    }
  }

  // ---------- fallos y reconexión ----------

  private degrade() {
    if (this.closed) return;
    const live = useLive.getState();
    if (live.conn === 'DEGRADED') return; // ya hay un reintento programado
    this.teardown();
    this.failures++;
    live.setConn('DEGRADED', this.failures);
    if (this.failures > MAX_AUTO_ATTEMPTS) return; // acción manual
    const base = BACKOFF_MS[Math.min(this.failures - 1, BACKOFF_MS.length - 1)];
    const delay = base * (0.8 + Math.random() * 0.4);
    this.timer = setTimeout(() => void this.connect(), delay);
  }

  private teardown() {
    const c = this.stomp;
    this.stomp = null;
    this.subs = [];
    if (c) {
      c.onWebSocketClose = () => {};
      c.onStompError = () => {};
      c.onWebSocketError = () => {};
      void c.deactivate({ force: true });
    }
  }

  // ---------- envío ----------

  /** La tirada la hace el servidor; el cliente solo pide la expresión y la visibilidad (§6.3). */
  sendRoll(expression: string, visibility: 'public' | 'private' | 'gm', actorId?: string) {
    const live = useLive.getState();
    if (live.conn !== 'LIVE' || !this.stomp?.connected) return;
    live.setError(null);
    // La ventaja/desventaja elegida se aplica a la siguiente tirada de 1d20 y se gasta.
    const mode = live.rollMode && /^\s*1?d20([+-]\d+)?\s*$/i.test(expression) ? live.rollMode : null;
    if (mode) live.setRollMode(null);
    this.stomp.publish({
      destination: `/app/games/${this.gameId}/dice.roll`,
      body: JSON.stringify({
        protocolVersion: 1,
        requestId: crypto.randomUUID(),
        type: 'DICE_ROLL_REQUEST',
        gameId: this.gameId,
        expression,
        visibility,
        actorId: actorId ?? null,
        ...(mode ? { mode } : {}),
      }),
    });
  }


  /** Solo en LIVE (contracts.md §8.4). Los intermedios se limitan a 20/s. */
  sendMove(sceneId: string, tokenId: string, x: number, y: number, end: boolean) {
    const live = useLive.getState();
    if (live.conn !== 'LIVE' || !this.stomp?.connected) return;
    if (!end) {
      const now = performance.now();
      if (now - this.lastThrottle < 50) return;
      this.lastThrottle = now;
    }
    if (!this.lastSentAt.has(tokenId)) this.lastSentAt.set(tokenId, performance.now());
    this.stomp.publish({
      destination: `/app/games/${this.gameId}/${end ? 'tokens.moveEnd' : 'tokens.move'}`,
      body: JSON.stringify({
        protocolVersion: 1,
        requestId: crypto.randomUUID(),
        type: end ? 'TOKEN_MOVE_END_REQUEST' : 'TOKEN_MOVE_REQUEST',
        gameId: this.gameId,
        sceneId,
        tokenId,
        x,
        y,
        rotation: 0,
      }),
    });
  }

  /** Señala un punto del mapa a toda la mesa (§6.5). */
  sendPing(x: number, y: number) {
    const live = useLive.getState();
    if (live.conn !== 'LIVE' || !this.stomp?.connected || !live.sceneId) return;
    this.stomp.publish({
      destination: `/app/games/${this.gameId}/pointer.ping`,
      body: JSON.stringify({ protocolVersion: 1, requestId: crypto.randomUUID(), type: 'PING_REQUEST', gameId: this.gameId, sceneId: live.sceneId, x, y }),
    });
  }

  /** Regla compartida: los tramos intermedios se limitan a 20/s; el borrado (null) siempre se envía. */
  sendRuler(seg: Segment | null) {
    const live = useLive.getState();
    if (live.conn !== 'LIVE' || !this.stomp?.connected || !live.sceneId) return;
    if (this.rulerTimer) clearTimeout(this.rulerTimer);
    this.rulerTimer = null;
    if (seg) {
      const wait = 50 - (performance.now() - this.lastRuler);
      // Si toca esperar, se envía el último tramo al acabar la espera: así el extremo final siempre llega.
      if (wait > 0) {
        this.rulerTimer = setTimeout(() => this.sendRuler(seg), wait);
        return;
      }
      this.lastRuler = performance.now();
    }
    this.stomp.publish({
      destination: `/app/games/${this.gameId}/pointer.ruler`,
      body: JSON.stringify({
        protocolVersion: 1, requestId: crypto.randomUUID(), type: 'RULER_REQUEST', gameId: this.gameId, sceneId: live.sceneId,
        ...(seg ?? { clear: true }),
      }),
    });
  }
}
