import type { MonsterBlock } from './StatBlock';

type Data = Record<string, any>; // eslint-disable-line @typescript-eslint/no-explicit-any

/** Criatura del bestiario (BestiaryService.Entry). {@code data} usa el formato de las fichas más el bloque monster. */
export interface BestiaryEntry {
  id: string;
  name: string;
  size: number;
  data: Data & { monster?: MonsterBlock };
  version: number;
  createdAt: string;
  updatedAt: string;
}

/** Centro de la vista del tablero en coordenadas del mapa: ahí aparecen las criaturas que se sacan. */
let center: () => { x: number; y: number } = () => ({ x: 0, y: 0 });
export const setViewCenter = (fn: () => { x: number; y: number }) => { center = fn; };
export const viewCenter = () => center();

/** Ejemplo para un bestiario vacío: el Goblin de las reglas básicas de D&D 5e. */
export const GOBLIN_EXAMPLE = {
  name: 'Goblin',
  size: 1,
  data: {
    schemaVersion: 1,
    ac: 15,
    hp: { current: 7, max: 7, temp: 0 },
    speed: 30,
    initiativeBonus: 0,
    abilities: { str: 8, dex: 14, con: 10, int: 10, wis: 8, cha: 8 },
    monster: {
      meta: 'Humanoide (trasgoide) Pequeño, Neutral malvado',
      description: 'Este pequeño y detestable humanoide de piel verde suele acompañar a otros trasgoides en combate, aunque su moral es baja y suelen echarse a correr cuando la situación se complica. Aunque es un combatiente mediocre, su gran número compensa esa deficiencia.',
      cr: '1/4',
      xp: 50,
      hpFormula: '2d6',
      armorNote: 'armadura de cuero, escudo',
      skillsText: 'Sigilo +6',
      senses: 'Visión en la oscuridad 60 pies, Percepción pasiva 9',
      languages: 'Común, goblin',
      traits: [{ name: 'Huida veloz', text: 'El trasgo puede realizar una acción de retirarse o esconderse como acción adicional en cada uno de sus turnos.' }],
      actions: [
        { name: 'Cimitarra', text: 'Ataque de arma cuerpo a cuerpo: +4 al ataque, alcance 5 pies, un objetivo. Impacto: 5 (1d6+2) puntos de daño cortante.', attack: 4, damage: '1d6+2' },
        { name: 'Arco corto', text: 'Ataque de arma a distancia: +4 al ataque, alcance 80/320 pies, un objetivo. Impacto: 5 (1d6+2) puntos de daño perforante.', attack: 4, damage: '1d6+2' },
      ],
    },
  },
};
