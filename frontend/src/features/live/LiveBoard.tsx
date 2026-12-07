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

  return (
    <Stage ref={stageRef} width={size.w} height={size.h} draggable onWheel={onWheel}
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
