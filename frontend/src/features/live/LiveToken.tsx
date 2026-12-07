import { memo } from 'react';
import { Circle, Group, Text } from 'react-konva';
import { dragging, useLive } from '../../shared/stores/liveStore';
import type { GameClient } from '../../shared/realtime/gameClient';

const FALLBACK = ['#c0392b', '#2980b9', '#27ae60', '#8e44ad', '#d35400', '#16a085'];
const colorOf = (id: string, c: string | null) => c ?? FALLBACK[id.charCodeAt(0) % FALLBACK.length];

// Selector granular: un movimiento remoto solo re-renderiza su token.
export const LiveToken = memo(function LiveToken({ id, client }: { id: string; client: GameClient }) {
  const token = useLive((s) => s.tokens[id]);
  const GRID = useLive((s) => s.scene?.gridSize ?? 70);
  const selected = useLive((s) => s.selectedId === id);
  const select = useLive((s) => s.select);
  const canMove = useLive((s) => {
    const t = s.tokens[id];
    return !!t && s.conn === 'LIVE' && (s.role === 'master' || (t.ownerId === s.selfId && !t.locked));
  });
  if (!token) return null;

  const send = (x: number, y: number, end: boolean) => {
    const sceneId = useLive.getState().sceneId;
    if (sceneId) client.sendMove(sceneId, id, x, y, end);
  };

  return (
    <Group
      x={token.x}
      y={token.y}
      opacity={token.visible ? 1 : 0.5}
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
      <Circle x={GRID / 2} y={GRID / 2} radius={GRID / 2 - 4} fill={colorOf(id, token.color)}
        stroke={selected ? '#facc15' : canMove ? '#fff' : '#888'} strokeWidth={selected ? 5 : 3} perfectDrawEnabled={false} />
      <Text x={0} y={GRID / 2 - 8} width={GRID} align="center" text={token.name} fontSize={14}
        fontStyle="bold" fill="#fff" listening={false} />
    </Group>
  );
});
