import { Rect, Shape } from 'react-konva';
import { GRID, MAP_H, MAP_W } from '../../shared/stores/boardStore';

// Mapa de prueba + cuadrícula en un solo Shape (listening=false: sin coste de hit-test).
export function MapAndGrid() {
  return (
    <>
      <Rect x={0} y={0} width={MAP_W} height={MAP_H} fill="#2b3a2f" listening={false} />
      <Rect x={GRID * 8} y={GRID * 2} width={GRID * 10} height={GRID * 6} fill="#3b2f26" stroke="#6b5a48" strokeWidth={4} listening={false} />
      <Shape
        listening={false}
        sceneFunc={(ctx, shape) => {
          ctx.beginPath();
          for (let x = 0; x <= MAP_W; x += GRID) {
            ctx.moveTo(x, 0);
            ctx.lineTo(x, MAP_H);
          }
          for (let y = 0; y <= MAP_H; y += GRID) {
            ctx.moveTo(0, y);
            ctx.lineTo(MAP_W, y);
          }
          ctx.strokeShape(shape);
        }}
        stroke="rgba(255,255,255,0.18)"
        strokeWidth={1}
      />
    </>
  );
}
