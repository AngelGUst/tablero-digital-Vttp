import { memo } from 'react';
import { Circle, Group, Text } from 'react-konva';
import { GRID, useBoard } from '../../shared/stores/boardStore';

// Selector granular: mover un token no re-renderiza los demás (PLAN-V2 §9.2).
export const Token = memo(function Token({ id }: { id: string }) {
  const token = useBoard((s) => s.tokens.find((t) => t.id === id));
  const moveToken = useBoard((s) => s.moveToken);
  if (!token) return null;

  const r = GRID / 2 - 4;
  return (
    <Group
      x={token.x}
      y={token.y}
      draggable
      onDragStart={(e) => e.target.moveToTop()}
      onDragEnd={(e) => {
        // Ajuste a la cuadrícula al soltar
        const x = Math.round(e.target.x() / GRID) * GRID;
        const y = Math.round(e.target.y() / GRID) * GRID;
        e.target.position({ x, y });
        moveToken(id, x, y);
      }}
    >
      <Circle x={GRID / 2} y={GRID / 2} radius={r} fill={token.color} stroke="#fff" strokeWidth={3} perfectDrawEnabled={false} />
      <Text
        x={0}
        y={GRID / 2 - 8}
        width={GRID}
        align="center"
        text={token.name}
        fontSize={14}
        fontStyle="bold"
        fill="#fff"
        listening={false}
      />
    </Group>
  );
});
