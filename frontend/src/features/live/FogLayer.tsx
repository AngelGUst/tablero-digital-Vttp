import { Shape } from 'react-konva';
import { api, ApiError } from '../../shared/api/http';
import { useLive } from '../../shared/stores/liveStore';

const MAX_CELLS = 4000; // por petición (contracts.md §7.18)

/**
 * Niebla de guerra: tapa todo el mapa menos las casillas reveladas. Es una máscara visual (permissions.md §4.5).
 * El jugador la ve opaca; el máster, translúcida y en morado (lo que solo ve él), para seguir viendo el mapa.
 */
export function FogLayer() {
  const fog = useLive((s) => s.fog);
  const scene = useLive((s) => s.scene);
  const master = useLive((s) => s.role === 'master');
  if (!fog?.enabled || !scene || fog.sceneId !== scene.id) return null;
  const g = scene.gridSize;
  return (
    <Shape
      listening={false}
      perfectDrawEnabled={false}
      opacity={master ? 0.5 : 1}
      sceneFunc={(context) => {
        // Un solo relleno con la regla par-impar: el rectángulo del mapa menos cada casilla revelada.
        // Así no quedan rendijas entre casillas vecinas, como pasaría borrándolas una a una.
        const ctx = context._context;
        ctx.beginPath();
        ctx.rect(0, 0, scene.width, scene.height);
        for (const key of fog.cells) {
          const i = key.indexOf(',');
          ctx.rect(Number(key.slice(0, i)) * g, Number(key.slice(i + 1)) * g, g, g);
        }
        ctx.fillStyle = master ? '#2a1f4a' : '#0b0908';
        ctx.fill('evenodd');
      }}
    />
  );
}

/** Envía un trazo del pincel, partido en peticiones de como mucho 4000 casillas. */
export async function sendFog(sceneId: string, reveal: [number, number][], hide: [number, number][]) {
  try {
    for (let i = 0; i < Math.max(reveal.length, hide.length); i += MAX_CELLS) {
      const r = reveal.slice(i, i + MAX_CELLS), h = hide.slice(i, i + MAX_CELLS);
      if (r.length + h.length > MAX_CELLS) {
        await patchFog(sceneId, { reveal: r });
        await patchFog(sceneId, { hide: h });
      } else {
        await patchFog(sceneId, { reveal: r, hide: h });
      }
    }
  } catch (e) {
    useLive.getState().setError({ code: 'FOG', message: e instanceof ApiError ? e.message : 'No se pudo guardar la niebla.' });
  }
}

export function patchFog(sceneId: string, body: { enabled?: boolean; reveal?: [number, number][]; hide?: [number, number][]; hideAll?: boolean }) {
  return api(`/scenes/${sceneId}/fog`, { method: 'PATCH', body: JSON.stringify(body) });
}
