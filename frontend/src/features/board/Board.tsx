import { useEffect, useRef, useState } from 'react';
import { Layer, Stage } from 'react-konva';
import type Konva from 'konva';
import { useBoard } from '../../shared/stores/boardStore';
import { Token } from './Token';
import { MapAndGrid } from './Grid';

const MIN_SCALE = 0.25;
const MAX_SCALE = 3;

const clamp = (v: number) => Math.min(MAX_SCALE, Math.max(MIN_SCALE, v));
const dist = (a: Touch, b: Touch) => Math.hypot(a.clientX - b.clientX, a.clientY - b.clientY);
const center = (a: Touch, b: Touch) => ({ x: (a.clientX + b.clientX) / 2, y: (a.clientY + b.clientY) / 2 });

export function Board() {
  const stageRef = useRef<Konva.Stage>(null);
  const [size, setSize] = useState({ w: window.innerWidth, h: window.innerHeight });
  const ids = useBoard((s) => s.tokens.map((t) => t.id).join('|'));
  const tokenIds = ids ? ids.split('|') : [];
  const pinch = useRef<{ dist: number; center: { x: number; y: number } } | null>(null);

  useEffect(() => {
    const onResize = () => setSize({ w: window.innerWidth, h: window.innerHeight });
    window.addEventListener('resize', onResize);
    return () => window.removeEventListener('resize', onResize);
  }, []);

  // Zoom con rueda, centrado en el puntero. Transforma el Stage, no cada token.
  const onWheel = (e: Konva.KonvaEventObject<WheelEvent>) => {
    e.evt.preventDefault();
    const stage = stageRef.current!;
    const pointer = stage.getPointerPosition();
    if (!pointer) return;
    const old = stage.scaleX();
    const next = clamp(e.evt.deltaY < 0 ? old * 1.1 : old / 1.1);
    const origin = { x: (pointer.x - stage.x()) / old, y: (pointer.y - stage.y()) / old };
    stage.scale({ x: next, y: next });
    stage.position({ x: pointer.x - origin.x * next, y: pointer.y - origin.y * next });
  };

  // Pinch con dos dedos: zoom + pan. Un dedo arrastra token o pan según dónde toque.
  const onTouchMove = (e: Konva.KonvaEventObject<TouchEvent>) => {
    const [t1, t2] = [e.evt.touches[0], e.evt.touches[1]];
    const stage = stageRef.current!;
    if (!t1 || !t2) return;
    e.evt.preventDefault();
    if (stage.isDragging()) stage.stopDrag();

    const c = center(t1, t2);
    const d = dist(t1, t2);
    if (!pinch.current) {
      pinch.current = { dist: d, center: c };
      return;
    }
    const old = stage.scaleX();
    const next = clamp(old * (d / pinch.current.dist));
    const origin = { x: (c.x - stage.x()) / old, y: (c.y - stage.y()) / old };
    stage.scale({ x: next, y: next });
    stage.position({
      x: c.x - origin.x * next + (c.x - pinch.current.center.x),
      y: c.y - origin.y * next + (c.y - pinch.current.center.y),
    });
    pinch.current = { dist: d, center: c };
  };

  return (
    <Stage
      ref={stageRef}
      width={size.w}
      height={size.h}
      draggable
      onWheel={onWheel}
      onTouchMove={onTouchMove}
      onTouchEnd={() => (pinch.current = null)}
    >
      <Layer listening={false}>
        <MapAndGrid />
      </Layer>
      <Layer>
        {tokenIds.map((id) => (
          <Token key={id} id={id} />
        ))}
      </Layer>
    </Stage>
  );
}
