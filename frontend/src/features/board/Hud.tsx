import { useEffect, useState } from 'react';
import { useBoard } from '../../shared/stores/boardStore';

function useFps() {
  const [fps, setFps] = useState(0);
  useEffect(() => {
    let frames = 0;
    let last = performance.now();
    let raf = 0;
    const loop = (now: number) => {
      frames++;
      if (now - last >= 500) {
        setFps(Math.round((frames * 1000) / (now - last)));
        frames = 0;
        last = now;
      }
      raf = requestAnimationFrame(loop);
    };
    raf = requestAnimationFrame(loop);
    return () => cancelAnimationFrame(raf);
  }, []);
  return fps;
}

const DICE = [4, 6, 8, 10, 12, 20, 100];

export function Hud() {
  const fps = useFps();
  const count = useBoard((s) => s.tokens.length);
  const rolls = useBoard((s) => s.rolls);
  const roll = useBoard((s) => s.roll);
  const addStress = useBoard((s) => s.addStressTokens);
  const reset = useBoard((s) => s.reset);

  const btn = 'rounded bg-slate-700 px-3 py-2 text-sm font-medium hover:bg-slate-600 active:bg-slate-500';

  return (
    <div className="pointer-events-none absolute inset-0 flex flex-col justify-between p-3">
      <div className="pointer-events-auto flex flex-wrap items-center gap-2 self-start rounded-lg bg-black/60 p-2">
        <span className={`rounded px-2 py-1 text-sm font-mono ${fps >= 55 ? 'bg-green-700' : fps >= 30 ? 'bg-yellow-700' : 'bg-red-700'}`}>
          {fps} fps
        </span>
        <span className="text-sm">{count} tokens</span>
        <button className={btn} onClick={() => addStress(30)}>+30 tokens</button>
        <button className={btn} onClick={reset}>Reset</button>
      </div>

      <div className="pointer-events-auto flex flex-wrap items-end gap-3 self-start rounded-lg bg-black/60 p-2">
        <div className="flex flex-wrap gap-1">
          {DICE.map((s) => (
            <button key={s} className={btn} onClick={() => roll(s)}>d{s}</button>
          ))}
        </div>
        <ol aria-live="polite" className="text-sm">
          {rolls.slice(0, 5).map((r) => (
            <li key={r.id} className="font-mono">d{r.sides}: <strong>{r.value}</strong></li>
          ))}
        </ol>
      </div>
    </div>
  );
}
