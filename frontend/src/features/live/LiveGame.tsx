import { useEffect, useMemo } from 'react';
import { GameClient } from '../../shared/realtime/gameClient';
import { useLive } from '../../shared/stores/liveStore';
import { LiveBoard } from './LiveBoard';
import { LiveHud } from './LiveHud';
import { ActorSheet } from './ActorSheet';
import { ActorsPanel } from './ActorsPanel';
import { DicePanel } from './DicePanel';
import { InitiativePanel } from './InitiativePanel';
import { QuickSheet } from './QuickSheet';
import { ScenePanel } from './ScenePanel';
import { TokenPanel } from './TokenPanel';

export function LiveGame({ gameId, selfId }: { gameId: string; selfId: string }) {
  const openActorId = useLive((s) => s.openActorId);
  const client = useMemo(() => new GameClient(gameId), [gameId]);

  useEffect(() => {
    useLive.getState().init(selfId, 'player');
    client.start();
    return () => client.stop(); // StrictMode: start/stop/start es seguro
  }, [client, selfId]);

  return (
    <>
      <LiveBoard client={client} />
      <LiveHud gameId={gameId} client={client} />
      <div className="pointer-events-none absolute right-3 top-14 flex max-h-[55%] w-64 flex-col gap-2 overflow-y-auto">
        <ScenePanel gameId={gameId} />
        <ActorsPanel gameId={gameId} />
      </div>
      <TokenPanel />
      <DicePanel client={client} />
      <InitiativePanel gameId={gameId} />
      <QuickSheet client={client} onOpenSheet={(id) => useLive.getState().openActor(id)} />
      {openActorId && <ActorSheet key={openActorId} actorId={openActorId} client={client} />}
    </>
  );
}
