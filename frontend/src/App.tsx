import { useEffect, useState } from 'react';
import { AuthScreen } from './features/auth/AuthScreen';
import { Board } from './features/board/Board';
import { Hud } from './features/board/Hud';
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

  if (status === 'loading') return <div className="h-full grid place-items-center text-white/50">Cargando…</div>;
  if (status === 'anon') return <AuthScreen />;

  if (!game) {
    return (
      <div className="relative h-full overflow-auto">
        <div className="absolute right-3 top-3 flex items-center gap-2 rounded bg-black/50 px-3 py-1 text-sm">
          <span>{user?.displayName ?? user?.username}</span>
          <button onClick={() => void logout()} className="text-sky-400 hover:underline">Salir</button>
        </div>
        <Lobby onOpen={setGame} />
      </div>
    );
  }

  // El tablero sigue siendo el prototipo local; se conecta a la partida en la Fase 3.
  return (
    <div className="relative h-full w-full overflow-hidden touch-none">
      <Board />
      <Hud />
      <button onClick={() => setGame(null)} className="absolute left-3 top-3 rounded bg-black/50 px-3 py-1 text-sm text-sky-400 hover:underline">
        ← {game.name}
      </button>
      <div className="absolute right-3 top-3 flex items-center gap-2 rounded bg-black/50 px-3 py-1 text-sm">
        <span>{user?.displayName ?? user?.username}</span>
        <button onClick={() => void logout()} className="text-sky-400 hover:underline">Salir</button>
      </div>
    </div>
  );
}
