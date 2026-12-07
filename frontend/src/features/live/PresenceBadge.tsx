import { useState } from 'react';
import { useLive } from '../../shared/stores/liveStore';

const ROLE: Record<string, string> = { master: 'máster', player: 'jugador', spectator: 'espectador' };

/** Quién está conectado. Uno mismo cuenta siempre como conectado. */
export function PresenceBadge() {
  const members = useLive((s) => s.members);
  const online = useLive((s) => s.online);
  const selfId = useLive((s) => s.selfId);
  const live = useLive((s) => s.conn === 'LIVE');
  const [open, setOpen] = useState(false);

  const isOn = (id: string) => live && (id === selfId || !!online[id]);
  const sorted = [...members].sort((a, b) => Number(isOn(b.userId)) - Number(isOn(a.userId)) || a.displayName.localeCompare(b.displayName));

  return (
    <div className="relative">
      <button className="rounded bg-slate-700 px-2 py-1 text-sm hover:bg-slate-600" aria-expanded={open} onClick={() => setOpen(!open)}>
        👥 {members.filter((m) => isOn(m.userId)).length}/{members.length}
      </button>
      {open && (
        <ul className="absolute left-0 top-full z-10 mt-1 w-52 space-y-1 rounded-lg bg-black/90 p-2 text-sm">
          {sorted.map((m) => (
            <li key={m.userId} className="flex items-center gap-2">
              <span aria-label={isOn(m.userId) ? 'conectado' : 'desconectado'}
                className={`h-2 w-2 shrink-0 rounded-full ${isOn(m.userId) ? 'bg-green-500' : 'bg-slate-600'}`} />
              <span className="flex-1 truncate">{m.displayName}</span>
              <span className="text-xs text-white/50">{ROLE[m.role] ?? m.role}</span>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}
