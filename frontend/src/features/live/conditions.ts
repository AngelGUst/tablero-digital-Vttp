/** Condiciones de 5e que el máster puede marcar en un token (las mismas que acepta el servidor). */
export const CONDITIONS: Record<string, { label: string; icon: string }> = {
  blinded: { label: 'Cegado', icon: '🙈' },
  charmed: { label: 'Hechizado', icon: '💕' },
  deafened: { label: 'Ensordecido', icon: '🔇' },
  exhaustion: { label: 'Agotamiento', icon: '😩' },
  frightened: { label: 'Asustado', icon: '😱' },
  grappled: { label: 'Agarrado', icon: '🤼' },
  incapacitated: { label: 'Incapacitado', icon: '💫' },
  invisible: { label: 'Invisible', icon: '👻' },
  paralyzed: { label: 'Paralizado', icon: '⚡' },
  petrified: { label: 'Petrificado', icon: '🗿' },
  poisoned: { label: 'Envenenado', icon: '🤢' },
  prone: { label: 'Derribado', icon: '🛌' },
  restrained: { label: 'Apresado', icon: '⛓️' },
  stunned: { label: 'Aturdido', icon: '😵' },
  unconscious: { label: 'Inconsciente', icon: '💤' },
  concentration: { label: 'Concentración', icon: '🧠' },
};
