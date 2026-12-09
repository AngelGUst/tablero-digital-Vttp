import { useEffect, useState } from 'react';
import { AuthScreen } from './features/auth/AuthScreen';
import { LiveGame } from './features/live/LiveGame';
import { Lobby } from './features/lobby/Lobby';
import { useAuth } from './shared/stores/authStore';

export function App() {
  const status = useAuth((s) => s.status);
  const user = useAuth((s) => s.user);
  const init = useAuth((s) => s.init);
  const logout = useAuth((s) => s.logout);
  const [game, setGame] = useState<{ id: string; name: string } | null>(null);

  useEffect(() => {
    void init();
  }, [init]);

  if (status === 'loading') return <div className="h-full grid place-items-center text-muted">Cargando…</div>;
  if (status === 'anon') return <AuthScreen />;

  if (!game) {
    return (
      <div className="relative h-full overflow-auto">
        <div className="absolute right-3 top-3 flex items-center gap-2 rounded border border-edge bg-panel/90 px-3 py-1 text-sm">
          <span>{user?.displayName ?? user?.username}</span>
          <button onClick={() => void logout()} className="text-info-soft hover:underline">Salir</button>
        </div>
        <Lobby onOpen={setGame} />
      </div>
    );
  }

  return (
    <div className="relative h-full w-full overflow-hidden touch-none">
      <LiveGame gameId={game.id} selfId={user!.id} />
      <button onClick={() => setGame(null)} className="absolute left-3 top-3 max-w-[55%] truncate rounded border border-edge bg-panel/90 px-3 py-1 font-title text-sm text-ink hover:underline">
        ← {game.name}
      </button>
      <div className="absolute right-3 top-3 flex items-center gap-2 rounded border border-edge bg-panel/90 px-3 py-1 text-sm">
        <span className="max-sm:hidden">{user?.displayName ?? user?.username}</span>
        <button onClick={() => void logout()} className="text-info-soft hover:underline">Salir</button>
      </div>
    </div>
  );
}
