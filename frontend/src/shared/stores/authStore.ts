import { create } from 'zustand';
import { authApi, hasSessionCookie, setSessionLostHandler, type UserDto } from '../api/http';

type Status = 'loading' | 'anon' | 'auth';

interface AuthState {
  status: Status;
  user: UserDto | null;
  init: () => Promise<void>;
  login: (identifier: string, password: string) => Promise<void>;
  register: (username: string, email: string, password: string, inviteCode?: string) => Promise<void>;
  logout: () => Promise<void>;
}

export const useAuth = create<AuthState>((set) => {
  setSessionLostHandler(() => set({ status: 'anon', user: null }));
  return {
    status: 'loading',
    user: null,
    init: async () => {
      // Sin cookie de sesión no hay nada que restaurar: evita un 401 inútil.
      if (!hasSessionCookie()) return set({ status: 'anon' });
      try {
        set({ status: 'auth', user: await authApi.restore() });
      } catch {
        set({ status: 'anon', user: null });
      }
    },
    login: async (identifier, password) => {
      set({ status: 'auth', user: await authApi.login(identifier, password) });
    },
    register: async (username, email, password, inviteCode) => {
      await authApi.register(username, email, password, inviteCode);
      set({ status: 'auth', user: await authApi.login(username, password) });
    },
    logout: async () => {
      await authApi.logout().catch(() => {});
      set({ status: 'anon', user: null });
    },
  };
});
