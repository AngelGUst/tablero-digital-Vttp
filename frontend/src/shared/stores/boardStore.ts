import { create } from 'zustand';

export const GRID = 70;
export const MAP_W = 2100;
export const MAP_H = 1400;

export interface TokenModel {
  id: string;
  name: string;
  x: number;
  y: number;
  color: string;
}

export interface RollModel {
  id: number;
  sides: number;
  value: number;
}

interface BoardState {
  tokens: TokenModel[];
  rolls: RollModel[];
  moveToken: (id: string, x: number, y: number) => void;
  addStressTokens: (n: number) => void;
  reset: () => void;
  roll: (sides: number) => void;
}

const COLORS = ['#c0392b', '#2980b9', '#27ae60', '#8e44ad', '#d35400', '#16a085', '#f1c40f'];

const initialTokens = (): TokenModel[] => [
  { id: 'aria', name: 'Aria', x: GRID * 3, y: GRID * 3, color: COLORS[0] },
  { id: 'goblin', name: 'Goblin', x: GRID * 6, y: GRID * 4, color: COLORS[2] },
];

let nextRoll = 1;
let nextStress = 1;

export const useBoard = create<BoardState>((set) => ({
  tokens: initialTokens(),
  rolls: [],
  moveToken: (id, x, y) =>
    set((s) => ({ tokens: s.tokens.map((t) => (t.id === id ? { ...t, x, y } : t)) })),
  addStressTokens: (n) =>
    set((s) => {
      const extra: TokenModel[] = Array.from({ length: n }, (_, i) => {
        const k = nextStress++;
        return {
          id: `s${k}`,
          name: `T${k}`,
          x: GRID * (1 + (i % 10) * 2),
          y: GRID * (10 + Math.floor(i / 10) * 2),
          color: COLORS[k % COLORS.length],
        };
      });
      return { tokens: [...s.tokens, ...extra] };
    }),
  reset: () => set({ tokens: initialTokens(), rolls: [] }),
  roll: (sides) =>
    set((s) => {
      // Solo prototipo: en producción el servidor tira (contracts.md §10).
      const buf = new Uint32Array(1);
      crypto.getRandomValues(buf);
      const value = (buf[0] % sides) + 1;
      return { rolls: [{ id: nextRoll++, sides, value }, ...s.rolls].slice(0, 10) };
    }),
}));
