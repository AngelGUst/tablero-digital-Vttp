import { useState, type FormEvent } from 'react';
import { api, ApiError } from '../../shared/api/http';
import { useLive, type ActorFull } from '../../shared/stores/liveStore';

type Kind = 'damage' | 'heal' | 'temp';

/**
 * Combate ágil: daño, curación y PG temporales sobre el valor actual (el servidor gasta primero los temporales), y
 * salvaciones contra muerte de un PJ a 0 PG. Lo usan la ficha rápida y el panel del token.
 */
export function HpControls({ actor }: { actor: ActorFull }) {
  const setActorFull = useLive((s) => s.setActorFull);
  const mode = useLive((s) => s.rollMode);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [critical, setCritical] = useState(false);
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const d = actor.data as Record<string, any>;
  const hp = d.hp as { current: number; max: number; temp?: number } | undefined;
  if (!hp || typeof hp.max !== 'number') return null;
  const pc = actor.type === 'pc';
  const ds = { successes: Number(d.deathSaves?.successes ?? 0), failures: Number(d.deathSaves?.failures ?? 0) };
  const down = hp.current === 0;
  const dead = pc && down && ds.failures >= 3;
  const stable = pc && down && !dead && ds.successes >= 3;

  async function send(path: string, body: unknown) {
    setBusy(true);
    setError(null);
    try {
      setActorFull(await api<ActorFull>(`/actors/${actor.id}/${path}`, { method: 'POST', body: JSON.stringify(body) }));
      return true;
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Sin conexión');
      return false;
    } finally {
      setBusy(false);
    }
  }

  function apply(kind: Kind, form: HTMLFormElement) {
    const amount = Number(new FormData(form).get('amount'));
    if (!Number.isInteger(amount) || amount < 0 || amount > 9999) return;
    void send('hp', { kind, amount, critical: kind === 'damage' && critical }).then((ok) => {
      if (ok) { form.reset(); setCritical(false); }
    });
  }

  const onSubmit = (e: FormEvent<HTMLFormElement>) => { e.preventDefault(); apply('damage', e.currentTarget); };
  const deathSave = () => void send('death-save', { mode: mode ?? 'normal' }).then((ok) => ok && useLive.getState().setRollMode(null));
  const pct = hp.max > 0 ? Math.round((hp.current / hp.max) * 100) : 0;
  const dot = (on: boolean, cls: string) => <span className={`inline-block h-3 w-3 rounded-full border ${on ? cls : 'border-edge'}`} />;
  const btn = 'rounded px-2 py-1 text-xs font-medium disabled:opacity-40';

  return (
    <div className="space-y-1" aria-label={`Puntos de golpe de ${actor.name}`}>
      <div className="flex items-center gap-2">
        <div className="h-2 flex-1 overflow-hidden rounded bg-bg" title={`${hp.current}/${hp.max} PG`}>
          <div className={`h-full ${pct > 50 ? 'bg-heal' : pct > 25 ? 'bg-warn' : 'bg-blood'}`} style={{ width: `${pct}%` }} />
        </div>
        <span className="font-mono text-xs">
          {hp.current}/{hp.max}{hp.temp ? <span className="text-info"> +{hp.temp}</span> : null} PG
        </span>
      </div>
      <form onSubmit={onSubmit} className="flex flex-wrap items-center gap-1">
        <input name="amount" type="number" min={0} max={9999} required placeholder="PG" aria-label="Cantidad de PG"
          className="w-14 rounded bg-bg px-1 py-0.5 text-center" />
        <button className={`${btn} bg-blood/70 hover:bg-blood`} disabled={busy} title="Daño (gasta primero los PG temporales). Enter">Daño</button>
        <button type="button" className={`${btn} bg-heal/40 hover:bg-heal/60`} disabled={busy}
          onClick={(e) => apply('heal', e.currentTarget.form!)}>Curar</button>
        <button type="button" className={`${btn} bg-info/30 hover:bg-info/50`} disabled={busy} title="Fija los PG temporales (no se suman)"
          onClick={(e) => apply('temp', e.currentTarget.form!)}>Temp.</button>
        {pc && down && !dead && (
          <label className="flex items-center gap-1 text-xs" title="Un crítico a 0 PG cuenta como dos fallos">
            <input type="checkbox" checked={critical} onChange={(e) => setCritical(e.target.checked)} />Crít.
          </label>
        )}
      </form>
      {pc && down && (
        <div className="flex flex-wrap items-center gap-2 rounded bg-bg/60 px-2 py-1 text-xs">
          {dead ? <b className="text-blood-soft">☠ Muerto</b> : stable ? <b className="text-heal">Estable</b> : <b className="text-warn">Inconsciente</b>}
          <span className="flex items-center gap-0.5" title="Éxitos">✓ {[0, 1, 2].map((i) => <span key={i}>{dot(i < ds.successes, 'border-heal bg-heal')}</span>)}</span>
          <span className="flex items-center gap-0.5" title="Fallos">✗ {[0, 1, 2].map((i) => <span key={i}>{dot(i < ds.failures, 'border-blood bg-blood')}</span>)}</span>
          {!dead && !stable && (
            <button className={`${btn} ml-auto bg-gold/80 text-bg hover:bg-gold`} disabled={busy} onClick={deathSave}>
              🎲 Salvación contra muerte
            </button>
          )}
        </div>
      )}
      {error && <p role="alert" className="text-xs text-blood-soft">{error}</p>}
    </div>
  );
}
