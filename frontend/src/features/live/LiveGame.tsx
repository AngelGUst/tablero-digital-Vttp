import { useEffect, useMemo } from 'react';
import { GameClient } from '../../shared/realtime/gameClient';
import { useLive } from '../../shared/stores/liveStore';
import { LiveBoard } from './LiveBoard';
import { LiveHud } from './LiveHud';
import { DicePanel } from './DicePanel';
import { InitiativePanel } from './InitiativePanel';
import { ScenePanel } from './ScenePanel';
import { TokenPanel } from './TokenPanel';

export function LiveGame({ gameId, selfId }: { gameId: string; selfId: string }) {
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
      <ScenePanel gameId={gameId} />
      <TokenPanel />
      <DicePanel client={client} />
      <InitiativePanel gameId={gameId} />
    </>
  );
}
