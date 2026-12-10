import { useEffect, useRef, useState } from 'react';
import { Layer, Stage } from 'react-konva';
import type Konva from 'konva';
import { useShallow } from 'zustand/react/shallow';
import { useLive } from '../../shared/stores/liveStore';
import type { GameClient } from '../../shared/realtime/gameClient';
import { SceneMap } from './SceneMap';
import { LiveToken } from './LiveToken';
import { PointerLayer } from './PointerLayer';
import { FogLayer, sendFog } from './FogLayer';
import { setViewCenter } from './bestiary';
import { usePointers, type Segment } from '../../shared/stores/pointerStore';

const clamp = (v: number) => Math.min(3, Math.max(0.25, v));

export function LiveBoard({ client }: { client: GameClient }) {
  const stageRef = useRef<Konva.Stage>(null);
  const [size, setSize] = useState({ w: window.innerWidth, h: window.innerHeight });
  const ids = useLive(useShallow((s) => Object.keys(s.tokens)));
  const tool = usePointers((s) => s.tool);
  const measuring = useRef(false);
  /** Trazo de niebla en curso: casillas tocadas (sin repetir) y si revela u oculta. */
  const stroke = useRef<{ mode: 'reveal' | 'hide'; cells: Map<string, [number, number]> } | null>(null);

  // Atajos: R regla, P ping, Esc vuelve a seleccionar. No mientras se escribe en un campo.
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => {
      const el = e.target as HTMLElement | null;
      if (e.ctrlKey || e.metaKey || e.altKey || el?.closest('input, textarea, select, [contenteditable]')) return;
      const p = usePointers.getState();
      if (e.key === 'Escape') p.setTool('select');
      else if (e.key === 'r' || e.key === 'R') p.setTool(p.tool === 'ruler' ? 'select' : 'ruler');
      else if (e.key === 'p' || e.key === 'P') p.setTool(p.tool === 'ping' ? 'select' : 'ping');
      else if ((e.key === 'f' || e.key === 'F') && useLive.getState().role === 'master') p.setTool(p.tool === 'fog' ? 'select' : 'fog');
    };
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, []);

  /** Punto del puntero en coordenadas del mapa (descontando zoom y desplazamiento). */
  const mapPoint = () => stageRef.current?.getRelativePointerPosition() ?? null;
  const grid = () => useLive.getState().scene?.gridSize ?? 70;
  /** La regla va de centro a centro de casilla. */
  const snap = (v: number) => (Math.floor(v / grid()) + 0.5) * grid();

  /** Casillas bajo el pincel (cuadrado de lado fogBrush centrado en el puntero), dentro del mapa. */
  const brushCells = (x: number, y: number): [number, number][] => {
    const scene = useLive.getState().scene;
    if (!scene) return [];
    const g = scene.gridSize, half = Math.floor(usePointers.getState().fogBrush / 2);
    const cols = Math.ceil(scene.width / g), rows = Math.ceil(scene.height / g);
    const c0 = Math.floor(x / g), r0 = Math.floor(y / g);
    const out: [number, number][] = [];
    for (let c = c0 - half; c <= c0 + half; c++)
      for (let r = r0 - half; r <= r0 + half; r++) if (c >= 0 && r >= 0 && c < cols && r < rows) out.push([c, r]);
    return out;
  };
  const paint = (x: number, y: number) => {
    const st = stroke.current;
    if (!st) return;
    const fresh = brushCells(x, y).filter(([c, r]) => !st.cells.has(`${c},${r}`));
    if (fresh.length === 0) return;
    for (const cell of fresh) st.cells.set(`${cell[0]},${cell[1]}`, cell);
    useLive.getState().paintFog(st.mode === 'reveal' ? fresh : [], st.mode === 'hide' ? fresh : []);
  };

  const onPointerDown = (e: Konva.KonvaEventObject<MouseEvent | TouchEvent>) => {
    if ('touches' in e.evt && e.evt.touches.length > 1) return; // dos dedos: zoom
    if ('button' in e.evt && e.evt.button !== 0) return;
    const p = mapPoint();
    if (!p) return;
    if ((tool === 'ping' || ('altKey' in e.evt && e.evt.altKey)) && useLive.getState().role !== 'spectator') {
      client.sendPing(p.x, p.y);
      return;
    }
    if (tool === 'fog') {
      if (useLive.getState().role !== 'master' || !useLive.getState().fog) return;
      // Mayúsculas invierte el pincel mientras se mantiene pulsada.
      const inverted = 'shiftKey' in e.evt && e.evt.shiftKey;
      const mode = usePointers.getState().fogMode;
      stroke.current = { mode: inverted ? (mode === 'reveal' ? 'hide' : 'reveal') : mode, cells: new Map() };
      paint(p.x, p.y);
      return;
    }
    if (tool !== 'ruler') return;
    measuring.current = true;
    const seg: Segment = { fromX: snap(p.x), fromY: snap(p.y), toX: snap(p.x), toY: snap(p.y) };
    usePointers.getState().setMine(seg);
  };
  const onPointerMove = () => {
    if (stroke.current) {
      const p = mapPoint();
      if (p) paint(p.x, p.y);
      return;
    }
    if (!measuring.current) return;
    const p = mapPoint();
    const cur = usePointers.getState().mine;
    if (!p || !cur) return;
    const next = { ...cur, toX: snap(p.x), toY: snap(p.y) };
    if (next.toX === cur.toX && next.toY === cur.toY) return;
    usePointers.getState().setMine(next);
    if (usePointers.getState().shareRuler) client.sendRuler(next);
  };
  const onPointerUp = () => {
    const st = stroke.current;
    if (st) {
      stroke.current = null;
      const sceneId = useLive.getState().fog?.sceneId;
      const cells = [...st.cells.values()];
      if (sceneId && cells.length) void sendFog(sceneId, st.mode === 'reveal' ? cells : [], st.mode === 'hide' ? cells : []);
      return;
    }
    if (!measuring.current) return;
    measuring.current = false;
    usePointers.getState().setMine(null);
    if (usePointers.getState().shareRuler) client.sendRuler(null);
  };

  // Centro de la pantalla en coordenadas del mapa: ahí aparecen las criaturas del bestiario.
  useEffect(() => {
    setViewCenter(() => {
      const st = stageRef.current;
      if (!st) return { x: 0, y: 0 };
      const s = st.scaleX();
      return { x: (window.innerWidth / 2 - st.x()) / s, y: (window.innerHeight / 2 - st.y()) / s };
    });
  }, []);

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
    if (a && !b) {
      if (measuring.current || stroke.current) e.evt.preventDefault();
      onPointerMove();
      return;
    }
    if (!a || !b) return;
    if (measuring.current || stroke.current) onPointerUp(); // el segundo dedo termina la regla o el trazo y pasa a zoom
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
  const endPinch = () => { pinch.current = null; onPointerUp(); };

  return (
    <Stage ref={stageRef} width={size.w} height={size.h} draggable={tool === 'select'} onWheel={onWheel}
      style={{ cursor: tool === 'select' ? 'default' : 'crosshair' }}
      onMouseDown={onPointerDown} onMouseMove={onPointerMove} onMouseUp={onPointerUp} onMouseLeave={onPointerUp}
      onTouchStart={onPointerDown} onTouchMove={onTouchMove} onTouchEnd={endPinch} onTouchCancel={endPinch}
      onClick={(e) => { if (!e.evt.altKey && e.target === e.target.getStage()) useLive.getState().select(null); }}>
      <Layer listening={false}>
        <SceneMap />
      </Layer>
      {/* La niebla tapa el mapa, no los tokens: los enemigos se esconden con "Visible para los jugadores". */}
      <Layer listening={false}>
        <FogLayer />
      </Layer>
      {/* Con la regla o el ping, los tokens no capturan el puntero: el clic llega al Stage. */}
      <Layer listening={tool === 'select'}>
        {ids.map((id) => (
          <LiveToken key={id} id={id} client={client} />
        ))}
      </Layer>
      <Layer listening={false}>
        <PointerLayer />
      </Layer>
    </Stage>
  );
}
