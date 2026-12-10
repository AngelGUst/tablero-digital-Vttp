import { useEffect, useState } from 'react';
import { Image as KImage, Rect, Shape } from 'react-konva';
import { useLive } from '../../shared/stores/liveStore';

/** Base de las URLs públicas de archivos. En producción: https://files.<dominio> (VITE_FILES_BASE). */
export const FILES_BASE: string = import.meta.env.VITE_FILES_BASE ?? '/files';

export function useImage(url: string | null) {
  const [img, setImg] = useState<HTMLImageElement | null>(null);
  useEffect(() => {
    setImg(null);
    if (!url) return;
    const i = new window.Image();
    i.onload = () => setImg(i);
    i.src = url;
    return () => {
      i.onload = null;
    };
  }, [url]);
  return img;
}

// Mapa de la escena activa + cuadrícula. listening=false: sin coste de hit-test.
export function SceneMap() {
  const scene = useLive((s) => s.scene);
  const img = useImage(scene?.mapKey ? `${FILES_BASE}/${scene.mapKey}` : null);
  if (!scene) return null;
  const { width, height, gridSize, gridType } = scene;

  return (
    <>
      {img ? (
        <KImage image={img} x={0} y={0} width={width} height={height} listening={false} />
      ) : (
        <Rect x={0} y={0} width={width} height={height} fill="#2a231e" listening={false} />
      )}
      {gridType === 'square' && (
        <Shape
          listening={false}
          sceneFunc={(ctx, shape) => {
            ctx.beginPath();
            for (let x = 0; x <= width; x += gridSize) {
              ctx.moveTo(x, 0);
              ctx.lineTo(x, height);
            }
            for (let y = 0; y <= height; y += gridSize) {
              ctx.moveTo(0, y);
              ctx.lineTo(width, y);
            }
            ctx.strokeShape(shape);
          }}
          stroke="rgba(255,255,255,0.22)"
          strokeWidth={1}
        />
      )}
    </>
  );
}
