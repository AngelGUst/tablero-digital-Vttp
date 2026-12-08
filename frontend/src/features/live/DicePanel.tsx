import { useState, type FormEvent } from 'react';
import type { GameClient } from '../../shared/realtime/gameClient';
import { useLive, type Roll } from '../../shared/stores/liveStore';

const QUICK = ['d4', 'd6', 'd8', 'd10', 'd12', 'd20', 'd100'];
const VIS = { public: 'Pública', private: 'Privada', gm: 'Solo máster' } as const;
const BADGE: Record<Roll['visibility'], string> = { public: '', private: '🔒', gm: '🎭' };

function Detail({ r }: { r: Roll }) {
  const values = r.result.terms.flatMap((t) => t.values);
  const mod = r.result.modifier;
  return (
    <span className="text-white/50">
      [{values.join(', ')}]{mod !== 0 && ` ${mod > 0 ? '+' : '−'}${Math.abs(mod)}`}
    </span>
  );
}

export function DicePanel({ client, className = '' }: { client: GameClient; className?: string }) {
  const rolls = useLive((s) => s.rolls);
  const conn = useLive((s) => s.conn);
  const error = useLive((s) => s.lastError);
  const role = useLive((s) => s.role);
  const [vis, setVis] = useState<keyof typeof VIS>('public');
  const live = conn === 'LIVE';
  const visibility = role === 'spectator' ? 'public' : vis;

  function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const input = new FormData(e.currentTarget).get('expr');
    const expr = String(input ?? '').trim();
    if (expr) client.sendRoll(expr, visibility);
  }

  const btn = 'rounded bg-slate-700 px-2 py-1 text-xs font-medium hover:bg-slate-600 disabled:opacity-40';

  return (
    <div className={`pointer-events-auto space-y-2 rounded-lg bg-black/60 p-2 text-sm ${className}`}>
      <div className="flex flex-wrap gap-1">
        {QUICK.map((d) => (
          <button key={d} disabled={!live} className={btn} onClick={() => client.sendRoll(d, visibility)}>{d}</button>
        ))}
      </div>
      <form onSubmit={submit} className="flex gap-1">
        <input name="expr" defaultValue="1d20" aria-label="Expresión de dados" maxLength={100}
          className="min-w-0 flex-1 rounded bg-[#1d2029] px-2 py-1 font-mono outline-none" />
        {role !== 'spectator' && (
          <select value={vis} onChange={(e) => setVis(e.target.value as keyof typeof VIS)} aria-label="Visibilidad"
            className="rounded bg-[#1d2029] px-1 py-1 text-xs">
            {Object.entries(VIS).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </select>
        )}
        <button disabled={!live} className={`${btn} px-3`}>Tirar</button>
      </form>
      {error && <p role="alert" className="text-xs text-red-400">{error.message}</p>}
      <ol aria-live="polite" className="max-h-40 space-y-0.5 overflow-y-auto font-mono text-xs">
        {rolls.length === 0 && <li className="text-white/40">Sin tiradas todavía.</li>}
        {rolls.slice(0, 20).map((r) => (
          <li key={r.rollId}>
            {BADGE[r.visibility]} <span className="text-sky-300">{r.userName}</span> {r.expression}:{' '}
            <strong className="text-base text-white">{r.result.total}</strong> <Detail r={r} />
          </li>
        ))}
      </ol>
    </div>
  );
}
