import { useState } from 'react';
import { createPortal } from 'react-dom';
import { api, ApiError } from '../../shared/api/http';
import { useLive, type InitiativeEntry } from '../../shared/stores/liveStore';
import { Modal } from './ActorSheet';
import { RollModeToggle } from './DicePanel';

/** ¿La entrada es de este usuario? La tira él, o es su token o su personaje. */
function useIsMine() {
  const selfId = useLive((s) => s.selfId);
  const tokens = useLive((s) => s.tokens);
  const actors = useLive((s) => s.actorsFull);
  return (e: InitiativeEntry) => e.rollerId === selfId
    || (!!e.tokenId && tokens[e.tokenId]?.ownerId === selfId)
    || (!!e.actorId && actors[e.actorId]?.type === 'pc' && actors[e.actorId]?.ownerId === selfId);
}

/** Botón del máster en la barra superior: elige quién entra y empieza el combate. */
export function CombatButton({ gameId, className }: { gameId: string; className: string }) {
  const phase = useLive((s) => s.initiative?.phase ?? null);
  const [open, setOpen] = useState(false);
  if (phase) return <span className="rounded bg-blood/30 px-3 py-2 text-sm font-medium">⚔ En combate</span>;
  return (
    <>
      <button className={className} onClick={() => setOpen(true)}>⚔ Combate</button>
      {open && createPortal(<StartDialog gameId={gameId} onClose={() => setOpen(false)} />, document.body)}
    </>
  );
}

function StartDialog({ gameId, onClose }: { gameId: string; onClose: () => void }) {
  const tokens = useLive((s) => s.tokens);
  const list = Object.values(tokens).sort((a, b) => a.name.localeCompare(b.name));
  const [out, setOut] = useState<Set<string>>(new Set()); // los desmarcados; por defecto entran todos
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const chosen = list.filter((t) => !out.has(t.id));

  const toggle = (id: string) => setOut((s) => {
    const n = new Set(s);
    if (n.has(id)) n.delete(id); else n.add(id);
    return n;
  });

  async function start() {
    setBusy(true);
    setError(null);
    try {
      await api(`/games/${gameId}/combat/start`, { method: 'POST', body: JSON.stringify({ tokenIds: chosen.map((t) => t.id) }) });
      onClose();
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Error de conexión');
      setBusy(false);
    }
  }

  return (
    <Modal title="⚔ Empezar combate" onClose={onClose}>
      <p className="mb-2 text-sm text-muted">
        Los jugadores tiran la iniciativa de sus personajes; los monstruos y PNJ tiran solos. Los ocultos entran sin que los vean.
      </p>
      {list.length === 0 && <p className="text-sm">No hay tokens en la escena.</p>}
      <ul className="max-h-72 space-y-1 overflow-y-auto text-sm">
        {list.map((t) => (
          <li key={t.id}>
            <label className="flex items-center gap-2">
              <input type="checkbox" checked={!out.has(t.id)} onChange={() => toggle(t.id)} />
              <span className="flex-1 truncate">{t.name}</span>
              {!t.visible && <span className="text-xs text-muted">oculto</span>}
            </label>
          </li>
        ))}
      </ul>
      {error && <p role="alert" className="mt-2 text-sm text-blood-soft">{error}</p>}
      <div className="mt-3 flex justify-end gap-2">
        <button className="rounded bg-panel-2 px-3 py-1 text-sm hover:bg-edge" onClick={onClose}>Cancelar</button>
        <button className="rounded bg-blood px-3 py-1 text-sm font-semibold hover:bg-blood-soft disabled:opacity-40"
          disabled={busy || chosen.length === 0} onClick={() => void start()}>
          ¡Al combate! ({chosen.length})
        </button>
      </div>
    </Modal>
  );
}

/** Aviso a los jugadores: tirar su iniciativa y, después, "Es tu turno". */
export function CombatPrompt() {
  const init = useLive((s) => s.initiative);
  const role = useLive((s) => s.role);
  const mode = useLive((s) => s.rollMode);
  const isMine = useIsMine();
  const [busy, setBusy] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  if (!init?.phase || role === 'spectator') return null;

  const mine = init.entries.filter((e) => e.value === null && e.rollerId === useLive.getState().selfId);
  const turn = init.phase === 'active' ? init.entries.find((e) => e.id === init.turnId) : undefined;

  async function roll(id: string) {
    setBusy(id);
    setError(null);
    try {
      await api(`/initiative/${id}/roll`, { method: 'POST', body: JSON.stringify({ mode: mode ?? 'normal' }) });
      useLive.getState().setRollMode(null); // la ventaja se gasta al tirar, como en los dados
    } catch (e) {
      setError(e instanceof ApiError ? e.message : 'Error de conexión');
    } finally {
      setBusy(null);
    }
  }

  if (init.phase === 'rolling' && mine.length > 0) {
    return (
      <div role="alertdialog" aria-label="Tira iniciativa"
        className="pointer-events-auto absolute left-1/2 top-32 z-10 w-80 -translate-x-1/2 rounded-xl border-2 border-blood bg-panel p-4 text-center shadow-2xl">
        <h2 className="font-title text-2xl font-bold text-blood-soft">¡Combate!</h2>
        <p className="mb-3">Tira iniciativa</p>
        <div className="mb-3"><RollModeToggle /></div>
        <div className="space-y-2">
          {mine.map((e) => (
            <button key={e.id} disabled={busy !== null} onClick={() => void roll(e.id)}
              className="w-full rounded-lg bg-gold/80 px-3 py-2 font-semibold text-bg hover:bg-gold disabled:opacity-50">
              🎲 {mine.length > 1 ? `Tirar por ${e.name}` : 'Tirar'}
            </button>
          ))}
        </div>
        {error && <p role="alert" className="mt-2 text-sm text-blood-soft">{error}</p>}
      </div>
    );
  }
  if (turn && isMine(turn) && role !== 'master') {
    return (
      <div role="status" className="pointer-events-none absolute left-1/2 top-32 z-10 -translate-x-1/2 rounded-full border-2 border-gold bg-panel px-5 py-2 font-title text-lg font-bold text-gold shadow-xl">
        Es tu turno{turn.name ? ` · ${turn.name}` : ''}
      </div>
    );
  }
  return null;
}
