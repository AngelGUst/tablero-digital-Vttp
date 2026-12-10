import { useState, type FormEvent } from 'react';
import { api, ApiError } from '../../shared/api/http';
import { ABILITIES, ABILITY_LABEL } from './actorSchema';
import { Modal } from './ActorSheet';
import { SIZE_LABEL, StatBlock, type MonsterAction, type MonsterTrait } from './StatBlock';
import type { BestiaryEntry } from './bestiary';

const DICE = /^\s*(\d{1,3})?d(4|6|8|10|12|20|100)([+-]\d{1,3})?\s*$/i;

interface Draft {
  name: string; size: number; meta: string; description: string;
  ac: string; armorNote: string; hpMax: string; hpFormula: string; speed: string; initiativeBonus: string;
  cr: string; xp: string; skillsText: string; senses: string; languages: string;
  abilities: Record<string, string>;
  traits: MonsterTrait[]; actions: (Omit<MonsterAction, 'attack'> & { attack: string })[];
}

const str = (v: unknown) => (v === undefined || v === null ? '' : String(v));

function toDraft(e: BestiaryEntry | null): Draft {
  const d = e?.data ?? {};
  const m = d.monster ?? {};
  return {
    name: e?.name ?? '', size: e?.size ?? 1, meta: str(m.meta), description: str(m.description),
    ac: str(d.ac ?? 10), armorNote: str(m.armorNote), hpMax: str(d.hp?.max ?? 1), hpFormula: str(m.hpFormula),
    speed: str(d.speed ?? 30), initiativeBonus: str(d.initiativeBonus ?? 0), cr: str(m.cr), xp: str(m.xp),
    skillsText: str(m.skillsText), senses: str(m.senses), languages: str(m.languages),
    abilities: Object.fromEntries(ABILITIES.map((a) => [a, str(d.abilities?.[a] ?? 10)])),
    traits: (m.traits ?? []).map((t: MonsterTrait) => ({ name: t.name, text: t.text ?? '' })),
    actions: (m.actions ?? []).map((a: MonsterAction) => ({ name: a.name, text: a.text ?? '', attack: str(a.attack), damage: a.damage ?? '' })),
  };
}

/** Borrador → cuerpo para el servidor. Devuelve los errores de lo que se puede comprobar aquí. */
function toBody(f: Draft): { body?: object; errors: string[] } {
  const errors: string[] = [];
  const int = (v: string, label: string, min: number, max: number, optional = false) => {
    if (v.trim() === '' && optional) return undefined;
    const n = Number(v);
    if (!Number.isInteger(n) || n < min || n > max) errors.push(`${label}: entero entre ${min} y ${max}`);
    return n;
  };
  const opt = (s: string) => (s.trim() === '' ? undefined : s.trim());
  if (!f.name.trim()) errors.push('Nombre: obligatorio');
  if (f.hpFormula.trim() && !DICE.test(f.hpFormula)) errors.push('Fórmula de PG: usa el formato 2d6 o 2d6+2');
  const hpMax = int(f.hpMax, 'PG', 1, 9999)!;
  const actions = f.actions.map((a, i) => {
    if (!a.name.trim()) errors.push(`Acción ${i + 1}: falta el nombre`);
    if (a.damage?.trim() && !DICE.test(a.damage)) errors.push(`${a.name || `Acción ${i + 1}`}: el daño debe ser como 1d6+2`);
    return { name: a.name.trim(), text: opt(a.text ?? ''), attack: int(a.attack, `${a.name || `Acción ${i + 1}`}: ataque`, -20, 30, true), damage: opt(a.damage ?? '') };
  });
  const traits = f.traits.map((t, i) => {
    if (!t.name.trim()) errors.push(`Rasgo ${i + 1}: falta el nombre`);
    return { name: t.name.trim(), text: opt(t.text ?? '') };
  });
  const data = {
    schemaVersion: 1,
    ac: int(f.ac, 'CA', 0, 40),
    hp: { current: hpMax, max: hpMax, temp: 0 },
    speed: int(f.speed, 'Velocidad', 0, 500),
    initiativeBonus: int(f.initiativeBonus, 'Bono de iniciativa', -20, 20),
    abilities: Object.fromEntries(ABILITIES.map((a) => [a, int(f.abilities[a], ABILITY_LABEL[a], 1, 30)])),
    monster: {
      meta: opt(f.meta), description: opt(f.description), cr: opt(f.cr), xp: int(f.xp, 'PX', 0, 1_000_000, true),
      hpFormula: opt(f.hpFormula), armorNote: opt(f.armorNote), skillsText: opt(f.skillsText),
      senses: opt(f.senses), languages: opt(f.languages), traits, actions,
    },
  };
  return errors.length ? { errors } : { body: { name: f.name.trim(), size: f.size, data }, errors };
}

/** Crear o editar una criatura del bestiario, con vista previa del bloque. */
export function BestiaryEditor({ entry, onClose, onSaved, onDeleted }: {
  entry: BestiaryEntry | null;
  onClose: () => void;
  onSaved: (e: BestiaryEntry) => void;
  onDeleted: (id: string) => void;
}) {
  const [f, setF] = useState<Draft>(() => toDraft(entry));
  const [errors, setErrors] = useState<string[]>([]);
  const [busy, setBusy] = useState(false);
  const [preview, setPreview] = useState(false);
  const set = <K extends keyof Draft>(k: K, v: Draft[K]) => setF((x) => ({ ...x, [k]: v }));

  async function save(e: FormEvent) {
    e.preventDefault();
    const { body, errors: local } = toBody(f);
    setErrors(local);
    if (!body) return;
    setBusy(true);
    try {
      const saved = entry
        ? await api<BestiaryEntry>(`/bestiary/${entry.id}`, { method: 'PUT', body: JSON.stringify({ ...body, version: entry.version }) })
        : await api<BestiaryEntry>('/bestiary', { method: 'POST', body: JSON.stringify(body) });
      onSaved(saved);
    } catch (err) {
      setErrors(err instanceof ApiError ? (err.fields?.length ? err.fields : [err.message]) : ['No se pudo conectar con el servidor.']);
    } finally {
      setBusy(false);
    }
  }

  async function remove() {
    if (!entry || !confirm(`¿Borrar "${entry.name}" del bestiario? Las criaturas ya puestas en partidas no se borran.`)) return;
    setBusy(true);
    try {
      await api(`/bestiary/${entry.id}`, { method: 'DELETE' });
      onDeleted(entry.id);
    } catch (err) {
      setErrors([err instanceof ApiError ? err.message : 'No se pudo conectar con el servidor.']);
      setBusy(false);
    }
  }

  const input = 'w-full rounded bg-bg px-2 py-1 outline-none';
  const field = (label: string, k: keyof Draft, props: React.InputHTMLAttributes<HTMLInputElement> = {}) => (
    <label>{label}<input className={input} value={f[k] as string} onChange={(e) => set(k, e.target.value as never)} {...props} /></label>
  );
  const previewBody = toBody(f).body as { name: string; data: Record<string, unknown> } | undefined;

  return (
    <Modal title={entry ? `Editar: ${entry.name}` : 'Nueva criatura'} onClose={onClose} wide>
      <div className="mb-3 flex gap-1 text-xs">
        <button type="button" aria-pressed={!preview} className={`rounded px-2 py-1 ${!preview ? 'bg-edge ring-1 ring-gold' : 'bg-panel-2'}`} onClick={() => setPreview(false)}>Editar</button>
        <button type="button" aria-pressed={preview} className={`rounded px-2 py-1 ${preview ? 'bg-edge ring-1 ring-gold' : 'bg-panel-2'}`} onClick={() => setPreview(true)}>Vista previa</button>
      </div>
      {preview && (previewBody
        ? <StatBlock name={previewBody.name} data={previewBody.data} />
        : <p className="text-sm text-muted">Corrige los errores para ver la vista previa.</p>)}
      {/* El formulario sigue montado en la vista previa: así "Guardar" funciona desde las dos pestañas. */}
      <form id="bestiary-form" onSubmit={save} className={preview ? 'hidden' : 'space-y-4 text-sm'}>
          <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
            <label className="col-span-2">Nombre<input className={input} value={f.name} maxLength={200} required onChange={(e) => set('name', e.target.value)} /></label>
            <label className="col-span-2">Tamaño en el mapa
              <select className={input} value={f.size} onChange={(e) => set('size', Number(e.target.value))}>
                {[1, 2, 3, 4].map((n) => <option key={n} value={n}>{SIZE_LABEL[n]}</option>)}
              </select>
            </label>
            <label className="col-span-2 sm:col-span-4">Tipo, tamaño y alineamiento
              <input className={input} value={f.meta} maxLength={200} placeholder="Humanoide (trasgoide) Pequeño, Neutral malvado" onChange={(e) => set('meta', e.target.value)} />
            </label>
            <label className="col-span-2 sm:col-span-4">Descripción
              <textarea rows={2} className={input} value={f.description} maxLength={4000} onChange={(e) => set('description', e.target.value)} />
            </label>
          </div>

          <div className="grid grid-cols-2 gap-2 sm:grid-cols-4">
            {field('CA', 'ac', { type: 'number' })}
            <label className="col-span-1 sm:col-span-3">Armadura<input className={input} value={f.armorNote} placeholder="armadura de cuero, escudo" onChange={(e) => set('armorNote', e.target.value)} /></label>
            {field('PG (promedio)', 'hpMax', { type: 'number' })}
            {field('Fórmula de PG', 'hpFormula', { placeholder: '2d6' })}
            {field('Velocidad (pies)', 'speed', { type: 'number' })}
            {field('Bono ini. extra', 'initiativeBonus', { type: 'number', title: 'Se suma al modificador de Destreza' })}
            {field('Valor de desafío', 'cr', { placeholder: '1/4' })}
            {field('PX', 'xp', { type: 'number' })}
          </div>

          <div className="grid grid-cols-3 gap-2 sm:grid-cols-6">
            {ABILITIES.map((a) => (
              <label key={a} className="text-center">{ABILITY_LABEL[a]}
                <input type="number" className={`${input} text-center`} value={f.abilities[a]}
                  onChange={(e) => set('abilities', { ...f.abilities, [a]: e.target.value })} />
              </label>
            ))}
          </div>

          <div className="grid grid-cols-1 gap-2 sm:grid-cols-3">
            {field('Habilidades', 'skillsText', { placeholder: 'Sigilo +6' })}
            {field('Sentidos', 'senses', { placeholder: 'Visión en la oscuridad 60 pies' })}
            {field('Idiomas', 'languages', { placeholder: 'Común, goblin' })}
          </div>

          <fieldset className="space-y-2">
            <legend className="font-semibold">Rasgos</legend>
            {f.traits.map((t, i) => (
              <div key={i} className="flex gap-1">
                <div className="flex-1 space-y-1">
                  <input className={input} placeholder="Nombre" value={t.name} onChange={(e) => set('traits', f.traits.map((x, j) => (j === i ? { ...x, name: e.target.value } : x)))} />
                  <textarea rows={2} className={input} placeholder="Descripción" value={t.text} onChange={(e) => set('traits', f.traits.map((x, j) => (j === i ? { ...x, text: e.target.value } : x)))} />
                </div>
                <button type="button" aria-label="Quitar rasgo" onClick={() => set('traits', f.traits.filter((_, j) => j !== i))}>✕</button>
              </div>
            ))}
            <button type="button" className="rounded bg-panel-2 px-2 py-1 text-xs" onClick={() => set('traits', [...f.traits, { name: '', text: '' }])}>+ Rasgo</button>
          </fieldset>

          <fieldset className="space-y-2">
            <legend className="font-semibold">Acciones</legend>
            {f.actions.map((a, i) => {
              const upd = (patch: Partial<Draft['actions'][number]>) => set('actions', f.actions.map((x, j) => (j === i ? { ...x, ...patch } : x)));
              return (
                <div key={i} className="flex gap-1">
                  <div className="flex-1 space-y-1">
                    <div className="flex gap-1">
                      <input className={input} placeholder="Nombre (Cimitarra)" value={a.name} onChange={(e) => upd({ name: e.target.value })} />
                      <input className="w-20 rounded bg-bg px-2" type="number" placeholder="Ataque" title="Bonificador de ataque (+4)" value={a.attack} onChange={(e) => upd({ attack: e.target.value })} />
                      <input className="w-24 rounded bg-bg px-2" placeholder="Daño" title="Dados de daño (1d6+2)" value={a.damage} onChange={(e) => upd({ damage: e.target.value })} />
                    </div>
                    <textarea rows={2} className={input} placeholder="Descripción" value={a.text} onChange={(e) => upd({ text: e.target.value })} />
                  </div>
                  <button type="button" aria-label="Quitar acción" onClick={() => set('actions', f.actions.filter((_, j) => j !== i))}>✕</button>
                </div>
              );
            })}
            <button type="button" className="rounded bg-panel-2 px-2 py-1 text-xs" onClick={() => set('actions', [...f.actions, { name: '', text: '', attack: '', damage: '' }])}>+ Acción</button>
          </fieldset>
      </form>

      {errors.length > 0 && <ul role="alert" className="mt-3 list-disc pl-5 text-xs text-blood-soft">{errors.map((m) => <li key={m}>{m}</li>)}</ul>}
      <div className="mt-4 flex justify-between gap-2">
        <div>{entry && <button type="button" disabled={busy} className="rounded bg-panel-2 px-3 py-1 text-blood-soft hover:bg-edge" onClick={() => void remove()}>Borrar</button>}</div>
        <div className="flex gap-2">
          <button type="button" className="rounded bg-panel-2 px-3 py-1 hover:bg-edge" onClick={onClose}>Cancelar</button>
          <button type="submit" form="bestiary-form" disabled={busy} className="rounded bg-gold px-3 py-1 font-medium text-bg hover:bg-gold/85 disabled:opacity-50">
            {busy ? 'Guardando…' : 'Guardar'}
          </button>
        </div>
      </div>
    </Modal>
  );
}
