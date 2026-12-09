import { useState, type FormEvent } from 'react';
import { ApiError } from '../../shared/api/http';
import { useAuth } from '../../shared/stores/authStore';

export function AuthScreen() {
  const login = useAuth((s) => s.login);
  const register = useAuth((s) => s.register);
  const [mode, setMode] = useState<'login' | 'register'>('login');
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const get = (k: string) => String(f.get(k) ?? '').trim();
    setBusy(true);
    setError(null);
    try {
      if (mode === 'login') await login(get('identifier'), String(f.get('password') ?? ''));
      else await register(get('username'), get('email'), String(f.get('password') ?? ''), get('inviteCode'));
    } catch (err) {
      if (err instanceof ApiError) {
        setError(err.fields?.length ? err.fields.join(' · ') : err.message);
      } else {
        setError('No se pudo conectar con el servidor.');
      }
    } finally {
      setBusy(false);
    }
  }

  const input = 'w-full rounded bg-bg border border-edge px-3 py-2 outline-none focus:border-gold';

  return (
    <div className="h-full grid place-items-center p-4">
      <form onSubmit={submit} className="w-full max-w-sm space-y-3 rounded-lg bg-panel p-6 shadow-xl">
        <h1 className="font-title text-xl font-semibold">{mode === 'login' ? 'Iniciar sesión' : 'Crear cuenta'}</h1>

        {mode === 'login' ? (
          <input name="identifier" placeholder="Usuario o correo" autoComplete="username" required className={input} />
        ) : (
          <>
            <input name="username" placeholder="Usuario" autoComplete="username" required minLength={3} maxLength={30}
              pattern="[A-Za-z0-9_.\-]+" className={input} />
            <input name="email" type="email" placeholder="Correo" autoComplete="email" required className={input} />
          </>
        )}
        <input name="password" type="password" placeholder="Contraseña" required minLength={mode === 'register' ? 10 : 1}
          autoComplete={mode === 'login' ? 'current-password' : 'new-password'} className={input} />
        {mode === 'register' && (
          <>
            <p className="text-xs text-muted">Mínimo 10 caracteres.</p>
            <input name="inviteCode" placeholder="Código de invitación (si lo pide el servidor)" className={input} />
          </>
        )}

        {error && <p role="alert" className="text-sm text-blood-soft">{error}</p>}

        <button disabled={busy} className="w-full rounded bg-gold text-bg py-2 font-medium hover:bg-gold/85 disabled:opacity-50">
          {busy ? 'Un momento…' : mode === 'login' ? 'Entrar' : 'Registrarme'}
        </button>
        <button type="button" onClick={() => { setMode(mode === 'login' ? 'register' : 'login'); setError(null); }}
          className="w-full text-sm text-info-soft hover:underline">
          {mode === 'login' ? '¿No tienes cuenta? Regístrate' : '¿Ya tienes cuenta? Inicia sesión'}
        </button>
      </form>
    </div>
  );
}
