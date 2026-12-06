import { Board } from './features/board/Board';
import { Hud } from './features/board/Hud';

export function App() {
  return (
    <div className="relative h-full w-full overflow-hidden touch-none">
      <Board />
      <Hud />
    </div>
  );
}
