import { z } from 'zod';

export const ABILITIES = ['str', 'dex', 'con', 'int', 'wis', 'cha'] as const;
export const ABILITY_LABEL: Record<(typeof ABILITIES)[number], string> = {
  str: 'FUE', dex: 'DES', con: 'CON', int: 'INT', wis: 'SAB', cha: 'CAR',
};

/** Habilidad → atributo del que depende (5e SRD). */
export const SKILLS: Record<string, { label: string; ability: (typeof ABILITIES)[number] }> = {
  acrobatics: { label: 'Acrobacias', ability: 'dex' },
  animal_handling: { label: 'Trato con animales', ability: 'wis' },
  arcana: { label: 'Arcanos', ability: 'int' },
  athletics: { label: 'Atletismo', ability: 'str' },
  deception: { label: 'Engaño', ability: 'cha' },
  history: { label: 'Historia', ability: 'int' },
  insight: { label: 'Perspicacia', ability: 'wis' },
  intimidation: { label: 'Intimidación', ability: 'cha' },
  investigation: { label: 'Investigación', ability: 'int' },
  medicine: { label: 'Medicina', ability: 'wis' },
  nature: { label: 'Naturaleza', ability: 'int' },
  perception: { label: 'Percepción', ability: 'wis' },
  performance: { label: 'Interpretación', ability: 'cha' },
  persuasion: { label: 'Persuasión', ability: 'cha' },
  religion: { label: 'Religión', ability: 'int' },
  sleight_of_hand: { label: 'Juego de manos', ability: 'dex' },
  stealth: { label: 'Sigilo', ability: 'dex' },
  survival: { label: 'Supervivencia', ability: 'wis' },
};

const int = (min: number, max: number) => z.number('Debe ser un número').int('Debe ser entero').min(min, `Mínimo ${min}`).max(max, `Máximo ${max}`);
const ability = int(1, 30);
const saveFlags = z.object({ str: z.boolean(), dex: z.boolean(), con: z.boolean(), int: z.boolean(), wis: z.boolean(), cha: z.boolean() });
const text = (max: number) => z.string().max(max, `Máximo ${max} caracteres`);

/** Espeja el núcleo que valida el servidor (ActorDataValidator): el servidor tiene la última palabra. */
export const actorFormSchema = z
  .object({
    name: z.string().trim().min(1, 'Obligatorio').max(200),
    level: int(1, 20),
    class: text(100),
    race: text(100),
    background: text(100),
    alignment: text(100),
    abilities: z.object({ str: ability, dex: ability, con: ability, int: ability, wis: ability, cha: ability }),
    hpCurrent: int(0, 9999),
    hpMax: int(0, 9999),
    hpTemp: int(0, 9999),
    ac: int(0, 40),
    speed: int(0, 500),
    initiativeBonus: int(-20, 20),
    proficiencyBonus: int(0, 10),
    saves: saveFlags,
    skills: z.record(z.string(), z.enum(['none', 'proficient', 'expertise'])),
    inventory: z.array(z.object({ name: z.string().trim().min(1, 'Obligatorio').max(100), qty: int(0, 99999) })).max(300),
    spells: z.array(z.object({ name: z.string().trim().min(1, 'Obligatorio').max(100), level: int(0, 9), prepared: z.boolean() })).max(300),
    notes: text(10000),
  })
  .refine((v) => v.hpCurrent <= v.hpMax, { path: ['hpCurrent'], message: 'No puede superar el máximo' });

export type ActorForm = z.infer<typeof actorFormSchema>;

export const mod = (score: number) => Math.floor((score - 10) / 2);
export const signed = (n: number) => `${n >= 0 ? '+' : '−'}${Math.abs(n)}`;

type Data = Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any

/** Ficha del servidor → valores del formulario (con valores por defecto para lo que falte). */
export function toForm(name: string, d: Data): ActorForm {
  const ab = d.abilities ?? {};
  const sv = d.saves ?? {};
  return {
    name,
    level: d.level ?? 1,
    class: d.class ?? '',
    race: d.race ?? '',
    background: d.background ?? '',
    alignment: d.alignment ?? '',
    abilities: { str: ab.str ?? 10, dex: ab.dex ?? 10, con: ab.con ?? 10, int: ab.int ?? 10, wis: ab.wis ?? 10, cha: ab.cha ?? 10 },
    hpCurrent: d.hp?.current ?? 0,
    hpMax: d.hp?.max ?? 0,
    hpTemp: d.hp?.temp ?? 0,
    ac: d.ac ?? 10,
    speed: d.speed ?? 30,
    initiativeBonus: d.initiativeBonus ?? 0,
    proficiencyBonus: d.proficiencyBonus ?? 2,
    saves: { str: !!sv.str, dex: !!sv.dex, con: !!sv.con, int: !!sv.int, wis: !!sv.wis, cha: !!sv.cha },
    skills: Object.fromEntries(Object.keys(SKILLS).map((k) => [k, d.skills?.[k] ?? 'none'])),
    inventory: (d.inventory ?? []).map((i: Data) => ({ name: i.name ?? '', qty: i.qty ?? 1 })),
    spells: (d.spells ?? []).map((s: Data) => ({ name: s.name ?? '', level: s.level ?? 0, prepared: !!s.prepared })),
    notes: d.notes ?? '',
  };
}

/** Valores del formulario → JSON Merge Patch para `data` (cadenas vacías = borrar la clave). */
export function toPatch(f: ActorForm): Data {
  const nullIfEmpty = (s: string) => (s.trim() === '' ? null : s.trim());
  return {
    level: f.level,
    class: nullIfEmpty(f.class),
    race: nullIfEmpty(f.race),
    background: nullIfEmpty(f.background),
    alignment: nullIfEmpty(f.alignment),
    abilities: f.abilities,
    hp: { current: f.hpCurrent, max: f.hpMax, temp: f.hpTemp },
    ac: f.ac,
    speed: f.speed,
    initiativeBonus: f.initiativeBonus,
    proficiencyBonus: f.proficiencyBonus,
    saves: f.saves,
    skills: f.skills,
    inventory: f.inventory,
    spells: f.spells,
    notes: nullIfEmpty(f.notes),
  };
}
