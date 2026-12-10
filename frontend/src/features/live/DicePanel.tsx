import { useState, type FormEvent } from 'react';
import type { GameClient } from '../../shared/realtime/gameClient';
import { useLive, type Roll, type RollMode } from '../../shared/stores/liveStore';

const QUICK = ['d4', 'd6', 'd8', 'd10', 'd12', 'd20', 'd100'];
const VIS = { public: 'Pública', private: 'Privada', gm: 'Solo máster' } as const;
const BADGE: Record<Roll['visibility'], string> = { public: '', private: '🔒', gm: '🎭' };

const ROW: Record<Roll['visibility'], string> = {
  public: 'border-transparent', private: 'border-info bg-info/10', gm: 'border-arcane bg-arcane/15',
};

/** 20 o 1 natural: solo con un único d20 (o el que se queda con ventaja/desventaja). */
function natural(r: Roll): 'crit' | 'fumble' | null {
  const [term, ...rest] = r.result.terms;
  if (!term || rest.length > 0 || term.sides !== 20) return null;
  const v = term.kept ?? (term.values.length === 1 ? term.values[0] : null);
  return v === 20 ? 'crit' : v === 1 ? 'fumble' : null;
}

function Detail({ r }: { r: Roll }) {
  const mod = r.result.modifier;
  // Con ventaja/desventaja se tacha el d20 descartado.
  const values = r.result.terms.flatMap((t) => {
    const dropped = t.kept === undefined ? -1 : t.values.indexOf(t.kept) === 0 ? 1 : 0;
    return t.values.map((v, i) => ({ v, dropped: i === dropped }));
  });
  return (
    <span className="text-muted">
      [{values.map(({ v, dropped }, i) => <span key={i}>{i > 0 && ', '}{dropped ? <s>{v}</s> : v}</span>)}]
      {mod !== 0 && ` ${mod > 0 ? '+' : '−'}${Math.abs(mod)}`}
      {r.result.mode && <span title={r.result.mode === 'advantage' ? 'Ventaja' : 'Desventaja'}> {r.result.mode === 'advantage' ? '▲' : '▼'}</span>}
    </span>
  );
}

const MODES: [RollMode | null, string, string][] = [
  [null, 'Normal', ''], ['advantage', '▲ Ventaja', 'ring-1 ring-heal bg-heal/25'], ['disadvantage', '▼ Desventaja', 'ring-1 ring-blood bg-blood/25'],
];

/** Ventaja o desventaja para la próxima tirada de 1d20; se gasta al tirar. */
export function RollModeToggle() {
  const mode = useLive((s) => s.rollMode);
  const set = useLive((s) => s.setRollMode);
  return (
    <div className="flex gap-1" role="group" aria-label="Ventaja o desventaja en el próximo d20">
      {MODES.map(([m, label, on]) => (
        <button key={label} type="button" aria-pressed={mode === m} onClick={() => set(m)}
          className={`flex-1 rounded px-1 py-0.5 text-xs ${mode === m ? (on || 'bg-edge') : 'bg-panel-2 hover:bg-edge'}`}>{label}</button>
      ))}
    </div>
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

  const btn = 'rounded bg-panel-2 px-2 py-1 text-xs font-medium hover:bg-edge disabled:opacity-40';

  return (
    <div className={`pointer-events-auto space-y-2 rounded-lg border border-edge bg-panel/90 p-2 text-sm ${className}`}>
      <div className="flex flex-wrap gap-1">
        {QUICK.map((d) => (
          <button key={d} disabled={!live} className={btn} onClick={() => client.sendRoll(d, visibility)}>{d}</button>
        ))}
      </div>
      <RollModeToggle />
      <form onSubmit={submit} className="flex gap-1">
        <input name="expr" defaultValue="1d20" aria-label="Expresión de dados" maxLength={100}
          className="min-w-0 flex-1 rounded bg-bg px-2 py-1 font-mono outline-none" />
        {role !== 'spectator' && (
          <select value={vis} onChange={(e) => setVis(e.target.value as keyof typeof VIS)} aria-label="Visibilidad"
            className="rounded bg-bg px-1 py-1 text-xs">
            {Object.entries(VIS).map(([k, v]) => <option key={k} value={k}>{v}</option>)}
          </select>
        )}
        <button disabled={!live} className={`${btn} px-3`}>Tirar</button>
      </form>
      {error && <p role="alert" className="text-xs text-blood-soft">{error.message}</p>}
      <ol aria-live="polite" className="max-h-40 space-y-0.5 overflow-y-auto font-mono text-xs">
        {rolls.length === 0 && <li className="text-muted">Sin tiradas todavía.</li>}
        {rolls.slice(0, 20).map((r, i) => {
          const nat = natural(r);
          // Solo se anima la tirada más reciente.
          const anim = i > 0 ? '' : nat === 'crit' ? 'motion-safe:animate-crit' : nat === 'fumble' ? 'motion-safe:animate-fumble' : '';
          return (
            <li key={r.rollId} className={`rounded border-l-2 px-1 ${ROW[r.visibility]} ${nat === 'crit' ? 'bg-gold/15' : ''} ${anim}`}>
              {BADGE[r.visibility]} <span className="text-info-soft">{r.userName}</span> {r.expression}:{' '}
              <strong className={`text-base ${nat === 'crit' ? 'text-gold' : nat === 'fumble' ? 'text-blood-soft' : 'text-ink'}`}>{r.result.total}</strong> <Detail r={r} />
              {nat && <span className={nat === 'crit' ? 'text-gold' : 'text-blood-soft'}> {nat === 'crit' ? '¡20 natural!' : 'pifia'}</span>}
            </li>
          );
        })}
      </ol>
    </div>
  );
}
