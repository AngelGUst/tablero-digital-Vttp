import { useCallback, useEffect, useState, type FormEvent } from 'react';
import { api, ApiError } from '../../shared/api/http';

interface GameSummary { id: string; name: string; role: string; createdAt: string }
interface Game extends GameSummary { inviteCode: string }

const ROLE: Record<string, string> = { master: 'Máster', player: 'Jugador', spectator: 'Espectador' };

/** Código que llega en un enlace de invitación (/?codigo=XXXX). */
const linkCode = () => new URLSearchParams(window.location.search).get('codigo')?.slice(0, 12) ?? '';

function forgetLinkCode() {
  const url = new URL(window.location.href);
  url.searchParams.delete('codigo');
  window.history.replaceState(null, '', url);
}

export function Lobby({ onOpen }: { onOpen: (g: GameSummary) => void }) {
  const [games, setGames] = useState<GameSummary[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [selected, setSelected] = useState<Game | null>(null);
  const [copied, setCopied] = useState<'code' | 'link' | null>(null);
  const [invitedCode, setInvitedCode] = useState(linkCode);

  const load = useCallback(async () => {
    try { setGames(await api<GameSummary[]>('/games')); } catch (e) { fail(e); }
  }, []);
  useEffect(() => { void load(); }, [load]);

  function fail(e: unknown) { setError(e instanceof ApiError ? e.message : 'No se pudo conectar con el servidor.'); }

  async function create(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const name = String(new FormData(form).get('name') ?? '').trim();
    setError(null);
    try {
      await api<Game>('/games', { method: 'POST', body: JSON.stringify({ name }) });
      form.reset();
      await load();
    } catch (err) { fail(err); }
  }

  async function join(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const inviteCode = String(new FormData(form).get('code') ?? '').trim();
    setError(null);
    try {
      await api<Game>('/games/join', { method: 'POST', body: JSON.stringify({ inviteCode }) });
      form.reset();
      // reset() devolvería el valor del enlace: se vacía a mano.
      (form.elements.namedItem('code') as HTMLInputElement).value = '';
      forgetLinkCode();
      setInvitedCode('');
      await load();
    } catch (err) { fail(err); }
  }

  async function showInvite(g: GameSummary) {
    setCopied(null);
    try { setSelected(await api<Game>(`/games/${g.id}`)); } catch (e) { fail(e); }
  }

  async function copy(what: 'code' | 'link', code: string) {
    const text = what === 'code' ? code : `${window.location.origin}/?codigo=${code}`;
    setError(null);
    try {
      await navigator.clipboard.writeText(text);
      setCopied(what);
    } catch {
      // Sin HTTPS (p. ej. por IP en la red local) el navegador no deja usar el portapapeles.
      setError(`No se pudo copiar. Cópialo a mano: ${text}`);
    }
  }

  const input = 'flex-1 rounded bg-bg border border-edge px-3 py-2 outline-none focus:border-gold';
  const btn = 'rounded bg-gold text-bg px-4 py-2 font-medium hover:bg-gold/85';

  const secondary = 'rounded border border-edge bg-panel-2 px-4 py-2 font-medium hover:bg-edge';

  return (
    <div className="mx-auto max-w-2xl space-y-6 p-6">
      <h1 className="font-title text-2xl font-semibold">Mis partidas</h1>
      {error && <p role="alert" className="text-sm text-blood-soft">{error}</p>}

      <ul className="space-y-2">
        {games.length === 0 && <li className="text-muted">Aún no tienes partidas. Crea una o únete con un código.</li>}
        {games.map((g) => (
          <li key={g.id} className="flex items-center gap-3 rounded bg-panel px-4 py-3">
            <button className="flex-1 text-left hover:text-info-soft" onClick={() => onOpen(g)}>
              <span className="font-medium">{g.name}</span>
              <span className="ml-2 text-xs text-muted">{ROLE[g.role] ?? g.role}</span>
            </button>
            <button className="text-sm text-info-soft hover:underline" onClick={() => void showInvite(g)}>Código</button>
          </li>
        ))}
      </ul>

      {selected && (
        <div className="space-y-2 rounded bg-panel px-4 py-3 text-sm">
          <p>
            Código de invitación de <b>{selected.name}</b>:{' '}
            <code className="select-all rounded bg-black/40 px-2 py-1 text-base tracking-widest">{selected.inviteCode}</code>
          </p>
          <div className="flex flex-wrap gap-2" aria-live="polite">
            <button className={secondary} onClick={() => void copy('code', selected.inviteCode)}>
              {copied === 'code' ? '✓ Código copiado' : 'Copiar código'}
            </button>
            <button className={secondary} onClick={() => void copy('link', selected.inviteCode)}>
              {copied === 'link' ? '✓ Enlace copiado' : 'Copiar enlace'}
            </button>
          </div>
        </div>
      )}

      <form onSubmit={create} className="flex gap-2">
        <input name="name" placeholder="Nombre de la nueva partida" required maxLength={200} className={input} />
        <button className={btn}>Crear</button>
      </form>
      {invitedCode && <p className="text-sm text-info-soft">Te han invitado a una partida: pulsa «Unirme».</p>}
      <form onSubmit={join} className="flex gap-2">
        <input name="code" placeholder="Código de invitación" defaultValue={invitedCode} required maxLength={12} className={input} />
        <button className={btn}>Unirme</button>
      </form>
    </div>
  );
}
