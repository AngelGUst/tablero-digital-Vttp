import { useEffect, useRef, useState } from 'react';
import { Layer, Stage } from 'react-konva';
import type Konva from 'konva';
import { useShallow } from 'zustand/react/shallow';
import { useLive } from '../../shared/stores/liveStore';
import type { GameClient } from '../../shared/realtime/gameClient';
import { SceneMap } from './SceneMap';
import { LiveToken } from './LiveToken';

const clamp = (v: number) => Math.min(3, Math.max(0.25, v));

export function LiveBoard({ client }: { client: GameClient }) {
  const stageRef = useRef<Konva.Stage>(null);
  const [size, setSize] = useState({ w: window.innerWidth, h: window.innerHeight });
  const ids = useLive(useShallow((s) => Object.keys(s.tokens)));

  useEffect(() => {
    const onResize = () => setSize({ w: window.innerWidth, h: window.innerHeight });
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  const onWheel = (e: Konva.KonvaEventObject<WheelEvent>) => {
    e.evt.preventDefault();
    const stage = stageRef.current!;
    const p = stage.getPointerPosition();
    if (!p) return;
    const old = stage.scaleX();
    const next = clamp(e.evt.deltaY < 0 ? old * 1.1 : old / 1.1);
    const o = { x: (p.x - stage.x()) / old, y: (p.y - stage.y()) / old };
    stage.scale({ x: next, y: next });
    stage.position({ x: p.x - o.x * next, y: p.y - o.y * next });
  };

  // Zoom con dos dedos: escala según la distancia y mantiene fijo el punto medio.
  const pinch = useRef<{ dist: number; x: number; y: number } | null>(null);
  const onTouchMove = (e: Konva.KonvaEventObject<TouchEvent>) => {
    const [a, b] = [e.evt.touches[0], e.evt.touches[1]];
    if (!a || !b) return;
    e.evt.preventDefault();
    const stage = stageRef.current!;
    if (stage.isDragging()) stage.stopDrag();
    const next = { dist: Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY), x: (a.clientX + b.clientX) / 2, y: (a.clientY + b.clientY) / 2 };
    const prev = pinch.current;
    pinch.current = next;
    if (!prev || prev.dist === 0) return;
    const old = stage.scaleX();
    const scale = clamp(old * (next.dist / prev.dist));
    const o = { x: (prev.x - stage.x()) / old, y: (prev.y - stage.y()) / old };
    stage.scale({ x: scale, y: scale });
    stage.position({ x: next.x - o.x * scale, y: next.y - o.y * scale });
  };
  const endPinch = () => { pinch.current = null; };

  return (
    <Stage ref={stageRef} width={size.w} height={size.h} draggable onWheel={onWheel}
      onTouchMove={onTouchMove} onTouchEnd={endPinch} onTouchCancel={endPinch}
      onClick={(e) => { if (e.target === e.target.getStage()) useLive.getState().select(null); }}>
      <Layer listening={false}>
        <SceneMap />
      </Layer>
      <Layer>
        {ids.map((id) => (
          <LiveToken key={id} id={id} client={client} />
        ))}
      </Layer>
    </Stage>
  );
}
