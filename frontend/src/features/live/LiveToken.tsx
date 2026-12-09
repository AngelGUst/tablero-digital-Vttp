import { memo } from 'react';
import { Circle, Group, Rect, Text } from 'react-konva';
import { dragging, useLive } from '../../shared/stores/liveStore';
import type { GameClient } from '../../shared/realtime/gameClient';

const FALLBACK = ['#E05A47', '#E8A33D', '#7DBF5A', '#3FB8A8', '#4F86E0', '#A06FE0', '#E06FB0', '#C9C1B0'];
const colorOf = (id: string, c: string | null) => c ?? FALLBACK[id.charCodeAt(0) % FALLBACK.length];

// Sin ámbar: se confundiría con el dorado del turno.
const OWNER_COLORS = ['#4F86E0', '#7DBF5A', '#E06FB0', '#3FB8A8', '#E05A47', '#C9C1B0'];
const GOLD = '#D4A24C';
const ARCANE = '#8B6FE0';
const hpColor = (ratio: number) => (ratio > 0.5 ? '#4F9D69' : ratio > 0.25 ? '#E0873A' : '#C2412D');

// Selector granular: un movimiento remoto solo re-renderiza su token.
export const LiveToken = memo(function LiveToken({ id, client }: { id: string; client: GameClient }) {
  const token = useLive((s) => s.tokens[id]);
  const GRID = useLive((s) => s.scene?.gridSize ?? 70);
  const selected = useLive((s) => s.selectedId === id);
  const select = useLive((s) => s.select);
  // Mismo criterio que el servidor: es mío si soy dueño del token o de su ficha (permissions.md §2).
  const canMove = useLive((s) => {
    const t = s.tokens[id];
    if (!t || s.conn !== 'LIVE') return false;
    if (s.role === 'master') return true;
    const ownsActor = !!t.actorId && s.actorsFull[t.actorId]?.ownerId === s.selfId;
    return !t.locked && (t.ownerId === s.selfId || ownsActor);
  });
  // Color por orden de llegada de los jugadores a la partida (members viene ordenado por joined_at).
  // El dueño de una ficha ajena no llega a los demás jugadores: ahí solo cuenta el dueño del token.
  const ownerColor = useLive((s) => {
    const t = s.tokens[id];
    const owner = t?.ownerId ?? (t?.actorId ? s.actorsFull[t.actorId]?.ownerId : null);
    const i = s.members.filter((m) => m.role === 'player').findIndex((m) => m.userId === owner);
    return i < 0 ? null : OWNER_COLORS[i % OWNER_COLORS.length];
  });
  // El servidor manda hp = null si este usuario no puede verlo.
  const hp = useLive((s) => {
    const actorId = s.tokens[id]?.actorId;
    return actorId ? s.actors[actorId]?.hp ?? null : null;
  });
  const isTurn = useLive((s) => {
    const entry = s.initiative?.entries.find((e) => e.id === s.initiative?.turnId);
    if (!entry) return false;
    if (entry.tokenId) return entry.tokenId === id;
    return !!entry.actorId && s.tokens[id]?.actorId === entry.actorId;
  });
  if (!token) return null;

  const send = (x: number, y: number, end: boolean) => {
    const sceneId = useLive.getState().sceneId;
    if (sceneId) client.sendMove(sceneId, id, x, y, end);
  };

  const center = GRID / 2;
  const ratio = hp && hp.max > 0 ? Math.min(1, Math.max(0, hp.current / hp.max)) : null;

  return (
    <Group
      x={token.x}
      y={token.y}
      opacity={token.visible ? 1 : 0.65}
      draggable={canMove}
      onClick={() => select(id)}
      onTap={() => select(id)}
      onDragStart={(e) => {
        dragging.add(id);
        e.target.moveToTop();
      }}
      onDragMove={(e) => send(e.target.x(), e.target.y(), false)}
      onDragEnd={(e) => {
        const x = Math.round(e.target.x() / GRID) * GRID;
        const y = Math.round(e.target.y() / GRID) * GRID;
        e.target.position({ x, y });
        send(x, y, true);
        dragging.delete(id);
      }}
    >
      {isTurn && (
        <Circle x={center} y={center} radius={center} stroke={GOLD} strokeWidth={5} shadowColor={GOLD}
          shadowBlur={18} listening={false} />
      )}
      {ownerColor && (
        <Circle x={center} y={center} radius={center - 4} stroke={ownerColor} strokeWidth={4}
          listening={false} perfectDrawEnabled={false} />
      )}
      <Circle x={center} y={center} radius={center - 7} fill={colorOf(id, token.color)}
        stroke={selected ? '#6CB4D1' : canMove ? '#fff' : '#888'} strokeWidth={selected ? 5 : 2} perfectDrawEnabled={false} />
      <Text x={0} y={center - 8} width={GRID} align="center" text={token.name} fontSize={14}
        fontStyle="bold" fill="#fff" listening={false} />
      {!token.visible && (
        <Circle x={center} y={center} radius={center - 2} stroke={ARCANE} strokeWidth={3} dash={[8, 5]}
          listening={false} />
      )}
      {ratio !== null && (
        <Group x={8} y={GRID - 11} listening={false}>
          <Rect width={GRID - 16} height={8} fill="#14110F" stroke="#000" strokeWidth={1} cornerRadius={3} />
          {ratio > 0 && <Rect width={(GRID - 16) * ratio} height={8} fill={hpColor(ratio)} cornerRadius={3} />}
        </Group>
      )}
    </Group>
  );
});
