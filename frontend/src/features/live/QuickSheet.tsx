import { useState } from 'react';
import { api, ApiError } from '../../shared/api/http';
import type { GameClient } from '../../shared/realtime/gameClient';
import { useLive, type ActorFull } from '../../shared/stores/liveStore';
import { ABILITIES, ABILITY_LABEL, SKILLS, mod, signed } from './actorSchema';
import { RollModeToggle } from './DicePanel';

type Tab = 'checks' | 'saves' | 'skills';

/** Acceso rápido: tiradas y PG del personaje sin abrir la hoja completa (no tapa el mapa). */
export function QuickSheet({ client, onOpenSheet, docked = false }: { client: GameClient; onOpenSheet: (id: string) => void; docked?: boolean }) {
  const selfId = useLive((s) => s.selfId);
  const role = useLive((s) => s.role);
  const full = useLive((s) => s.actorsFull);
  const setActorFull = useLive((s) => s.setActorFull);
  const [open, setOpen] = useState(false);
  const [tab, setTab] = useState<Tab>('checks');
  const [chosen, setChosen] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);

  // Jugador: sus personajes. Máster: cualquier ficha, para tirar por PNJ y monstruos.
  const mine = Object.values(full).filter((a) => (role === 'master' ? true : a.type === 'pc' && a.ownerId === selfId));
  if (role === 'spectator' || mine.length === 0) return null;
  const actor: ActorFull = mine.find((a) => a.id === chosen) ?? mine[0];
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  const d = actor.data as Record<string, any>;
  const score = (a: (typeof ABILITIES)[number]) => Number(d.abilities?.[a] ?? 10);
  const prof = Number(d.proficiencyBonus ?? 2);
  const hp = d.hp as { current: number; max: number; temp?: number } | undefined;

  const roll = (bonus: number) => client.sendRoll(`d20${bonus >= 0 ? '+' : '-'}${Math.abs(bonus)}`, 'public', actor.id);

  async function changeHp(delta: number) {
    if (!hp || busy) return;
    const current = Math.max(0, Math.min(hp.max, hp.current + delta));
    if (current === hp.current) return;
    setBusy(true);
    setError(null);
    try {
      const latest = useLive.getState().actorsFull[actor.id] ?? actor;
      setActorFull(await api<ActorFull>(`/actors/${actor.id}`, {
        method: 'PATCH',
        body: JSON.stringify({ version: latest.version, data: { hp: { current } } }),
      }));
    } catch (e) {
      if (e instanceof ApiError && e.status === 409 && e.body?.current) setActorFull(e.body.current as ActorFull);
      else setError(e instanceof ApiError ? e.message : 'Sin conexión');
    } finally {
      setBusy(false);
    }
  }

  const chip = 'rounded bg-panel-2 px-2 py-1 text-xs hover:bg-edge';

  if (!open && !docked) {
    return (
      <button className="pointer-events-auto absolute bottom-3 left-1/2 -translate-x-1/2 rounded-full border border-edge bg-panel/95 px-3 py-1 text-sm hover:bg-panel-2"
        onClick={() => setOpen(true)}>
        🎲 {actor.name}{hp ? ` · ${hp.current}/${hp.max} PG` : ''}
      </button>
    );
  }

  return (
    <div className={`pointer-events-auto space-y-2 rounded-lg border border-edge bg-panel/95 p-2 text-sm ${docked ? '' : 'absolute bottom-3 left-1/2 w-[min(34rem,calc(100%-34rem))] min-w-72 -translate-x-1/2'}`}>
      <div className="flex flex-wrap items-center gap-2">
        {mine.length > 1 ? (
          <select className="min-w-0 flex-1 rounded bg-bg px-1" value={actor.id} onChange={(e) => setChosen(e.target.value)}>
            {mine.map((a) => <option key={a.id} value={a.id}>{a.name}</option>)}
          </select>
        ) : <b className="min-w-0 flex-1 truncate">{actor.name}</b>}
        {hp && (
          <span className="flex items-center gap-1 font-mono" aria-label="Puntos de golpe">
            <button className={chip} disabled={busy} onClick={() => void changeHp(-5)}>−5</button>
            <button className={chip} disabled={busy} onClick={() => void changeHp(-1)}>−1</button>
            <span className="w-16 text-center">{hp.current}/{hp.max}</span>
            <button className={chip} disabled={busy} onClick={() => void changeHp(1)}>+1</button>
            <button className={chip} disabled={busy} onClick={() => void changeHp(5)}>+5</button>
          </span>
        )}
        <button className={chip} title="Abrir la hoja completa" onClick={() => onOpenSheet(actor.id)}>Hoja</button>
        {!docked && <button className={chip} aria-label="Minimizar" onClick={() => setOpen(false)}>▾</button>}
      </div>

      <RollModeToggle />
      <div className="flex gap-1">
        {([['checks', 'Atributos'], ['saves', 'Salvaciones'], ['skills', 'Habilidades']] as const).map(([k, label]) => (
          <button key={k} className={`rounded px-2 py-0.5 text-xs ${tab === k ? 'bg-edge ring-1 ring-gold' : 'bg-panel-2 hover:bg-edge'}`} onClick={() => setTab(k)}>{label}</button>
        ))}
        <button className={`${chip} ml-auto`} title="d20 + Destreza + bono de iniciativa"
          onClick={() => roll(mod(score('dex')) + Number(d.initiativeBonus ?? 0))}>Iniciativa</button>
      </div>

      {tab !== 'skills' ? (
        <div className="grid grid-cols-6 gap-1">
          {ABILITIES.map((a) => {
            const bonus = mod(score(a)) + (tab === 'saves' && d.saves?.[a] ? prof : 0);
            return (
              <button key={a} className="rounded bg-panel-2 py-1 hover:bg-edge" onClick={() => roll(bonus)}
                title={tab === 'saves' ? `Salvación de ${ABILITY_LABEL[a]}` : `Prueba de ${ABILITY_LABEL[a]}`}>
                <div className="text-[10px] text-muted">{ABILITY_LABEL[a]}{tab === 'saves' && d.saves?.[a] ? ' ●' : ''}</div>
                <div className="font-mono">{signed(bonus)}</div>
              </button>
            );
          })}
        </div>
      ) : (
        <div className="grid max-h-40 grid-cols-2 gap-1 overflow-y-auto sm:grid-cols-3">
          {Object.entries(SKILLS).map(([key, s]) => {
            const lvl = d.skills?.[key];
            const bonus = mod(score(s.ability)) + (lvl === 'proficient' ? prof : lvl === 'expertise' ? prof * 2 : 0);
            return (
              <button key={key} className={`flex justify-between rounded px-2 py-1 text-left hover:bg-edge ${lvl && lvl !== 'none' ? 'bg-panel-2' : 'bg-panel-2'}`} onClick={() => roll(bonus)}>
                <span className="truncate text-xs">{s.label}</span><span className="font-mono text-xs">{signed(bonus)}</span>
              </button>
            );
          })}
        </div>
      )}
      {error && <p role="alert" className="text-xs text-blood-soft">{error}</p>}
    </div>
  );
}
