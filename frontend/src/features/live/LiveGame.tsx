import { useEffect, useMemo, useState, useSyncExternalStore } from 'react';
import { GameClient } from '../../shared/realtime/gameClient';
import { useLive } from '../../shared/stores/liveStore';
import { ActorSheet } from './ActorSheet';
import { ActorsPanel } from './ActorsPanel';
import { BestiaryPanel } from './BestiaryPanel';
import { CombatPrompt } from './Combat';
import { DicePanel } from './DicePanel';
import { InitiativePanel } from './InitiativePanel';
import { LiveBoard } from './LiveBoard';
import { LiveHud } from './LiveHud';
import { QuickSheet } from './QuickSheet';
import { ScenePanel } from './ScenePanel';
import { TokenPanel } from './TokenPanel';

/** Pantalla estrecha o baja (móvil, tableta en vertical): los paneles flotantes se encimarían. */
const COMPACT = window.matchMedia('(max-width: 1023px), (max-height: 649px)');
const subscribe = (onChange: () => void) => {
  COMPACT.addEventListener('change', onChange);
  return () => COMPACT.removeEventListener('change', onChange);
};

type Tab = 'character' | 'dice' | 'initiative' | 'game' | 'token';

export function LiveGame({ gameId, selfId }: { gameId: string; selfId: string }) {
  const openActorId = useLive((s) => s.openActorId);
  const compact = useSyncExternalStore(subscribe, () => COMPACT.matches);
  const client = useMemo(() => new GameClient(gameId), [gameId]);

  useEffect(() => {
    useLive.getState().init(selfId, 'player');
    client.start();
    return () => client.stop(); // StrictMode: start/stop/start es seguro
  }, [client, selfId]);

  const openActor = (id: string) => useLive.getState().openActor(id);

  return (
    <>
      <LiveBoard client={client} />
      <LiveHud gameId={gameId} client={client} compact={compact}
        below={compact ? undefined : <InitiativePanel gameId={gameId} className="w-64" />} />
      {compact ? (
        <BottomTabs gameId={gameId} client={client} onOpenSheet={openActor} />
      ) : (
        <>
          <div className="pointer-events-none absolute right-3 top-14 flex max-h-[55%] w-64 flex-col gap-2 overflow-y-auto">
            <ScenePanel gameId={gameId} />
            <ActorsPanel gameId={gameId} />
            <BestiaryPanel gameId={gameId} />
          </div>
          <TokenPanel gameId={gameId} className="absolute bottom-3 right-3 max-h-[calc(45%-1rem)] w-64 overflow-y-auto" />
          <DicePanel client={client} className="absolute bottom-20 left-3 w-72" />
          <QuickSheet client={client} onOpenSheet={openActor} />
        </>
      )}
      <CombatPrompt />
      {openActorId && <ActorSheet key={openActorId} actorId={openActorId} client={client} />}
    </>
  );
}

/** Un panel a la vez sobre una barra inferior; el resto de la pantalla queda para el mapa. */
function BottomTabs({ gameId, client, onOpenSheet }: { gameId: string; client: GameClient; onOpenSheet: (id: string) => void }) {
  const [tab, setTab] = useState<Tab | null>(null);
  const hasCharacter = useLive((s) => s.role !== 'spectator'
    && Object.values(s.actorsFull).some((a) => s.role === 'master' || (a.type === 'pc' && a.ownerId === s.selfId)));
  const hasToken = useLive((s) => s.role === 'master' && !!s.selectedId && !!s.tokens[s.selectedId]);

  const tabs: [Tab, string, boolean][] = [
    ['character', 'Personaje', hasCharacter],
    ['dice', 'Dados', true],
    ['initiative', 'Combate', true],
    ['game', 'Fichas', true],
    ['token', 'Token', hasToken],
  ];
  const active = tabs.some(([k, , shown]) => k === tab && shown) ? tab : null;
  // Los paneles siguen montados y solo se ocultan: así no se pierde lo elegido (p. ej. la visibilidad de la tirada).
  const show = (k: Tab) => (active === k ? '' : 'hidden');

  return (
    <div className="pointer-events-none absolute inset-x-0 bottom-0 flex flex-col">
      <div className={`mx-auto max-h-[50dvh] w-full max-w-lg touch-pan-y overflow-y-auto px-2 pb-1 ${active ? '' : 'hidden'}`}>
        <div className={show('character')}><QuickSheet client={client} onOpenSheet={onOpenSheet} docked /></div>
        <DicePanel client={client} className={show('dice')} />
        <InitiativePanel gameId={gameId} className={show('initiative')} />
        <div className={`space-y-2 ${show('game')}`}>
          <ActorsPanel gameId={gameId} />
          <BestiaryPanel gameId={gameId} />
          <ScenePanel gameId={gameId} />
        </div>
        <TokenPanel gameId={gameId} className={show('token')} />
      </div>
      <nav className="pointer-events-auto flex gap-1 border-t border-edge bg-panel p-1 pb-[max(0.25rem,env(safe-area-inset-bottom))]">
        {tabs.filter(([, , shown]) => shown).map(([k, label]) => (
          <button key={k} aria-pressed={active === k} onClick={() => setTab(active === k ? null : k)}
            className={`min-w-0 flex-1 truncate rounded py-2 text-xs font-medium ${active === k ? 'bg-edge ring-1 ring-gold' : 'bg-panel-2'}`}>
            {label}
          </button>
        ))}
      </nav>
    </div>
  );
}
