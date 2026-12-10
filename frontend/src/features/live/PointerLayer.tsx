import { useEffect, useRef } from 'react';
import { Circle, Group, Label, Line, Tag, Text } from 'react-konva';
import Konva from 'konva';
import { useLive } from '../../shared/stores/liveStore';
import { measure, usePointers, type Ping, type Segment } from '../../shared/stores/pointerStore';
import { userColor } from './LiveToken';

/** Regla y pings dibujados encima de los tokens. No escucha eventos: la entrada la gestiona LiveBoard. */
export function PointerLayer() {
  const grid = useLive((s) => s.scene?.gridSize ?? 70);
  const members = useLive((s) => s.members);
  const selfId = useLive((s) => s.selfId);
  const mine = usePointers((s) => s.mine);
  // Se selecciona el objeto (referencia estable) y se recorre al pintar: un selector que crea tuplas nuevas
  // nunca sería "igual" y provocaría un bucle de renders.
  const rulers = Object.entries(usePointers((s) => s.rulers));
  const pings = usePointers((s) => s.pings);

  return (
    <>
      {rulers.map(([by, seg]) => (
        <Ruler key={by} seg={seg} grid={grid} color={userColor(members, by)}
          who={members.find((m) => m.userId === by)?.displayName} />
      ))}
      {mine && <Ruler seg={mine} grid={grid} color={userColor(members, selfId)} />}
      {pings.map((p) => <PingMark key={p.id} ping={p} grid={grid} color={userColor(members, p.by)} />)}
    </>
  );
}

function Ruler({ seg, grid, color, who }: { seg: Segment; grid: number; color: string; who?: string }) {
  const { cells, feet } = measure(seg, grid);
  const font = Math.max(12, grid * 0.28);
  const text = `${cells} ${cells === 1 ? 'casilla' : 'casillas'} · ${feet} pies${who ? ` · ${who}` : ''}`;
  return (
    <Group listening={false}>
      <Line points={[seg.fromX, seg.fromY, seg.toX, seg.toY]} stroke="#1a1410" strokeWidth={grid * 0.1 + 3} lineCap="round" opacity={0.6} />
      <Line points={[seg.fromX, seg.fromY, seg.toX, seg.toY]} stroke={color} strokeWidth={grid * 0.07} lineCap="round" dash={[grid * 0.2, grid * 0.12]} />
      <Circle x={seg.fromX} y={seg.fromY} radius={grid * 0.1} fill={color} />
      <Circle x={seg.toX} y={seg.toY} radius={grid * 0.12} fill={color} stroke="#1a1410" strokeWidth={2} />
      <Label x={seg.toX + grid * 0.25} y={seg.toY - grid * 0.55}>
        <Tag fill="#1a1410" opacity={0.88} cornerRadius={4} stroke={color} strokeWidth={1} />
        <Text text={text} fontSize={font} padding={font * 0.35} fill="#efe6d4" fontStyle="bold" />
      </Label>
    </Group>
  );
}

/** Dos ondas que se expanden y se desvanecen sobre un punto fijo. */
function PingMark({ ping, grid, color }: { ping: Ping; grid: number; color: string }) {
  const a = useRef<Konva.Circle>(null);
  const b = useRef<Konva.Circle>(null);
  useEffect(() => {
    const timers: ReturnType<typeof setTimeout>[] = [];
    const tweens: Konva.Tween[] = [];
    [a.current, b.current].forEach((node, i) => {
      if (!node) return;
      const t = new Konva.Tween({ node, radius: grid * 1.3, opacity: 0, duration: 1.1, easing: Konva.Easings.EaseOut });
      tweens.push(t);
      timers.push(setTimeout(() => t.play(), i * 450));
    });
    return () => {
      for (const t of timers) clearTimeout(t);
      for (const t of tweens) t.destroy();
    };
  }, [grid]);
  return (
    <Group listening={false}>
      <Circle ref={a} x={ping.x} y={ping.y} stroke={color} strokeWidth={grid * 0.08} radius={grid * 0.15} />
      <Circle ref={b} x={ping.x} y={ping.y} stroke={color} strokeWidth={grid * 0.05} radius={grid * 0.15} />
      <Circle x={ping.x} y={ping.y} radius={grid * 0.1} fill={color} stroke="#1a1410" strokeWidth={2} />
    </Group>
  );
}
