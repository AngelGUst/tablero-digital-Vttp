import { ABILITIES, ABILITY_LABEL, mod, signed } from './actorSchema';

type Data = Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any

export interface MonsterAction { name: string; text?: string; attack?: number; damage?: string }
export interface MonsterTrait { name: string; text?: string }
/** Bloque "monster" de la ficha (ActorDataValidator.monster en el servidor). */
export interface MonsterBlock {
  meta?: string;
  description?: string;
  cr?: string;
  xp?: number;
  hpFormula?: string;
  armorNote?: string;
  skillsText?: string;
  senses?: string;
  languages?: string;
  traits?: MonsterTrait[];
  actions?: MonsterAction[];
}

export const SIZE_LABEL: Record<number, string> = { 1: 'Mediano o menor (1×1)', 2: 'Grande (2×2)', 3: 'Enorme (3×3)', 4: 'Gargantuesco (4×4)' };

/**
 * Bloque de estadísticas al estilo del manual. Con {@code onRoll}, cada ataque y cada daño tienen su botón de dado.
 * El texto se muestra tal cual (React lo escapa): nada de HTML del usuario.
 */
export function StatBlock({ name, data, onRoll }: { name: string; data: Data; onRoll?: (expression: string, label: string) => void }) {
  const m: MonsterBlock = data.monster ?? {};
  const ab = data.abilities ?? {};
  const dexMod = mod(ab.dex ?? 10);
  const init = dexMod + (data.initiativeBonus ?? 0);
  // Sin onRoll (vista previa) se muestra la expresión como texto.
  const roll = (expr: string, label: string) => !onRoll ? <span className="ml-1 font-mono">{expr}</span> : (
    <button type="button" className="ml-1 rounded bg-panel-2 px-1.5 font-mono text-xs hover:bg-edge hover:text-gold"
      title={`Tirar ${expr}`} onClick={() => onRoll(expr, label)}>
      {expr} 🎲
    </button>
  );
  // "7 (2d6)", o "2 / 7 (2d6)" si está herido.
  let hpText: string | undefined;
  if (data.hp) {
    const hurt = data.hp.current !== undefined && data.hp.current !== data.hp.max;
    hpText = (hurt ? `${data.hp.current} / ` : '') + String(data.hp.max) + (m.hpFormula ? ` (${m.hpFormula})` : '');
  }
  const line = (label: string, value?: React.ReactNode) => value !== undefined && value !== '' && value !== null && (
    <p><span className="font-semibold">{label}:</span> {value}</p>
  );

  return (
    <div className="space-y-2 text-sm">
      <div>
        <h3 className="font-title text-lg font-semibold">{name}</h3>
        {m.meta && <p className="italic text-muted">{m.meta}</p>}
      </div>
      {m.description && <p className="whitespace-pre-line">{m.description}</p>}
      <div className="space-y-0.5">
        {line('Clase de armadura', data.ac !== undefined ? `${data.ac}${m.armorNote ? ` (${m.armorNote})` : ''}` : undefined)}
        {line('Iniciativa', <>{signed(init)}{roll(`d20${init >= 0 ? '+' : '-'}${Math.abs(init)}`, 'Iniciativa')}</>)}
        {line('Puntos de golpe', hpText)}
        {line('Valor de desafío', m.cr ? `${m.cr}${m.xp !== undefined ? ` (${m.xp} PX)` : ''}` : undefined)}
        {line('Velocidad', data.speed !== undefined ? `${data.speed} pies` : undefined)}
      </div>
      <div className="grid grid-cols-6 border-y border-edge py-1 text-center">
        {ABILITIES.map((a) => {
          const score = ab[a] ?? 10;
          return (
            <div key={a}>
              <div className="text-xs font-semibold text-muted">{ABILITY_LABEL[a]}</div>
              {onRoll ? (
                <button type="button" className="font-mono hover:text-gold" title={`Prueba de ${ABILITY_LABEL[a]}`}
                  onClick={() => onRoll(`d20${mod(score) >= 0 ? '+' : '-'}${Math.abs(mod(score))}`, ABILITY_LABEL[a])}>
                  {score} ({signed(mod(score))})
                </button>
              ) : <div className="font-mono">{score} ({signed(mod(score))})</div>}
            </div>
          );
        })}
      </div>
      <div className="space-y-0.5">
        {line('Habilidades', m.skillsText)}
        {line('Sentidos', m.senses)}
        {line('Idiomas', m.languages)}
      </div>
      {!!m.traits?.length && (
        <section>
          <h4 className="border-b border-edge font-title text-base">Rasgos</h4>
          {m.traits.map((t, i) => <p key={i} className="mt-1"><span className="font-semibold italic">{t.name}.</span> {t.text}</p>)}
        </section>
      )}
      {!!m.actions?.length && (
        <section>
          <h4 className="border-b border-edge font-title text-base">Acciones</h4>
          {m.actions.map((a, i) => (
            <div key={i} className="mt-1">
              <span className="font-semibold italic">{a.name}.</span> {a.text}
              {(a.attack !== undefined || a.damage) && (
                <div className="mt-0.5 flex flex-wrap items-center gap-x-3 text-xs text-muted">
                  {a.attack !== undefined && <span>Ataque {signed(a.attack)}{roll(`d20${a.attack >= 0 ? '+' : '-'}${Math.abs(a.attack)}`, `${a.name}: ataque`)}</span>}
                  {a.damage && <span>Daño{roll(a.damage, `${a.name}: daño`)}</span>}
                </div>
              )}
            </div>
          ))}
        </section>
      )}
    </div>
  );
}
