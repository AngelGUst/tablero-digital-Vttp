// Prueba del Día 7 sin navegador: dos clientes STOMP reales contra el backend.
// Uso: node scripts/spike-day7.mjs [http://localhost:8080]
import { Client } from '@stomp/stompjs';

const HTTP = process.argv[2] ?? 'http://localhost:8080';
const WS = HTTP.replace(/^http/, 'ws') + '/ws';
const N = 200;          // movimientos medidos
const INTERVAL = 50;    // 20/s: el máximo que el contrato permite al cliente

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));
const pct = (a, p) => { const s = [...a].sort((x, y) => x - y); return s[Math.min(s.length - 1, Math.floor((p / 100) * s.length))]; };

async function http(path, { method = 'GET', token, body } = {}) {
  const r = await fetch(HTTP + '/api/v1' + path, {
    method,
    headers: { ...(body ? { 'Content-Type': 'application/json' } : {}), ...(token ? { Authorization: 'Bearer ' + token } : {}) },
    body: body ? JSON.stringify(body) : undefined,
  });
  if (!r.ok) throw new Error(`${method} ${path} -> ${r.status} ${await r.text()}`);
  return r.status === 204 ? null : r.json();
}

async function user(tag) {
  const u = `${tag}${Date.now().toString(36)}`;
  await http('/auth/register', { method: 'POST', body: { username: u, email: `${u}@x.com`, password: 'correct-horse-1' } });
  const l = await http('/auth/login', { method: 'POST', body: { identifier: u, password: 'correct-horse-1' } });
  return { id: l.user.id, token: l.accessToken };
}

function connect(token, onConnect) {
  return new Promise((resolve, reject) => {
    const c = new Client({
      brokerURL: WS,
      connectHeaders: { Authorization: 'Bearer ' + token, 'X-VTT-Protocol': '1' },
      reconnectDelay: 0,
      onConnect: () => { onConnect?.(c); resolve(c); },
      onStompError: (f) => reject(new Error('STOMP ' + f.headers.message)),
      onWebSocketError: reject,
    });
    c.activate();
  });
}

const master = await user('m');
const player = await user('p');
const g = await http('/games', { method: 'POST', token: master.token, body: { name: 'Spike día 7' } });
await http('/games/join', { method: 'POST', token: player.token, body: { inviteCode: g.inviteCode } });
const state0 = await http(`/games/${g.id}/state`, { token: master.token });
const sceneId = state0.activeSceneId;
const tok = await http(`/games/${g.id}/tokens`, { method: 'POST', token: master.token, body: { name: 'Aria', x: 0, y: 0 } });

// ---- 1. Latencia A -> servidor -> B ----
const sentAt = new Map();   // version -> performance.now()
const lat = [];
let lastSeqB = 0, outOfOrder = 0, versionsB = [];
const A = await connect(master.token);
const B = await connect(player.token, (c) => c.subscribe(`/topic/games/${g.id}/tokens`, (m) => {
  const ev = JSON.parse(m.body);
  if (ev.type !== 'TOKEN_MOVED' && ev.type !== 'TOKEN_MOVE_END') return;
  if (ev.seq <= lastSeqB) outOfOrder++;
  lastSeqB = ev.seq; versionsB.push(ev.version);
  const t0 = sentAt.get(ev.version);
  if (t0 !== undefined) lat.push(performance.now() - t0);
}));
await sleep(300);

const send = (c, x, y, end, version) => {
  sentAt.set(version, performance.now());
  c.publish({
    destination: `/app/games/${g.id}/${end ? 'tokens.moveEnd' : 'tokens.move'}`,
    body: JSON.stringify({ protocolVersion: 1, requestId: crypto.randomUUID(), type: end ? 'TOKEN_MOVE_END_REQUEST' : 'TOKEN_MOVE_REQUEST',
      gameId: g.id, sceneId, tokenId: tok.id, x, y, rotation: 0 }),
  });
};
let v = 0;
for (let i = 1; i <= N; i++) { v++; send(A, i * 3, i * 2, i === N, v); await sleep(INTERVAL); }
await sleep(500);

console.log(`\n== 1. Latencia (${lat.length}/${N} eventos medidos, 20 mov/s) ==`);
console.log(`   extremo a extremo A -> servidor -> B: p50 ${pct(lat, 50).toFixed(1)} ms · p95 ${pct(lat, 95).toFixed(1)} ms · p99 ${pct(lat, 99).toFixed(1)} ms · máx ${Math.max(...lat).toFixed(1)} ms`);
console.log(`   perdidos: ${N - lat.length} · fuera de orden: ${outOfOrder} · versiones consecutivas: ${versionsB.every((x, i) => i === 0 || x === versionsB[i - 1] + 1)}`);

// ---- 2. Caída de B y resincronización con snapshot + buffer ----
await B.forceDisconnect();
await sleep(200);
const MISSED = 40;
for (let i = 1; i <= MISSED; i++) { v++; send(A, 1000 + i * 5, 500 + i, i === MISSED, v); await sleep(INTERVAL); }

// B reconecta aplicando el algoritmo de contracts.md §8.3
const buffer = []; const seen = new Set();
let syncing = true;
let applied = { x: null, y: null, version: 0 };
const apply = (ev) => { if (ev.version > applied.version) applied = { x: ev.x, y: ev.y, version: ev.version }; };
const B2 = await connect(player.token, (c) => c.subscribe(`/topic/games/${g.id}/tokens`, (m) => {
  const ev = JSON.parse(m.body);
  if (seen.has(ev.eventId)) return; seen.add(ev.eventId);
  if (ev.type !== 'TOKEN_MOVED' && ev.type !== 'TOKEN_MOVE_END') return;
  syncing ? buffer.push(ev) : apply(ev);
}));
// Durante la ventana de sincronización el máster sigue moviendo: estos eventos pueden llegar antes o después del snapshot.
const during = (async () => { for (let i = 1; i <= 10; i++) { v++; send(A, 2000 + i, 900 + i, i === 10, v); await sleep(INTERVAL); } })();
const t0 = performance.now();
const snap = await http(`/games/${g.id}/state`, { token: player.token });
const snapMs = performance.now() - t0;
const st = snap.tokens.find((t) => t.id === tok.id);
applied = { x: st.x, y: st.y, version: st.version };
buffer.sort((a, b) => a.seq - b.seq);
for (const ev of buffer) if (ev.seq > snap.lastSeq) apply(ev);
buffer.length = 0; syncing = false;
await during; await sleep(500);

const truth = await http(`/games/${g.id}/state`, { token: master.token });
const tt = truth.tokens.find((t) => t.id === tok.id);
console.log(`\n== 2. Resincronización tras caída (${MISSED} movimientos perdidos + 10 durante el sync) ==`);
console.log(`   snapshot: ${snapMs.toFixed(0)} ms · lastSeq ${snap.lastSeq} · token en snapshot v${st.version}`);
console.log(`   estado de B tras sync: (${applied.x}, ${applied.y}) v${applied.version}`);
console.log(`   estado real en servidor: (${tt.x}, ${tt.y}) v${tt.version}`);
const ok = applied.x === tt.x && applied.y === tt.y && applied.version === tt.version;
console.log(`   ${ok ? 'OK: B converge con el servidor' : 'FALLO: B NO converge'}`);

A.deactivate(); B2.deactivate();
await sleep(200);
process.exit(ok ? 0 : 1);
