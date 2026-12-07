import { useEffect } from 'react';
import { AuthScreen } from './features/auth/AuthScreen';
import { Board } from './features/board/Board';
import { Hud } from './features/board/Hud';
import { useAuth } from './shared/stores/authStore';

export function App() {
  const status = useAuth((s) => s.status);
  const user = useAuth((s) => s.user);
  const init = useAuth((s) => s.init);
  const logout = useAuth((s) => s.logout);

  useEffect(() => {
    void init();
  }, [init]);

  if (status === 'loading') return <div className="h-full grid place-items-center text-white/50">Cargando…</div>;
  if (status === 'anon') return <AuthScreen />;

  return (
    <div className="relative h-full w-full overflow-hidden touch-none">
      <Board />
      <Hud />
      <div className="absolute right-3 top-3 flex items-center gap-2 rounded bg-black/50 px-3 py-1 text-sm">
        <span>{user?.displayName ?? user?.username}</span>
        <button onClick={() => void logout()} className="text-sky-400 hover:underline">Salir</button>
      </div>
    </div>
  );
}
