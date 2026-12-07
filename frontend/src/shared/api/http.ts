export interface UserDto {
  id: string;
  username: string;
  email: string;
  displayName: string | null;
}

interface TokenResponse {
  accessToken: string;
  expiresIn: number;
  user: UserDto;
}

export class ApiError extends Error {
  constructor(
    public status: number,
    public code: string,
    message: string,
    public fields?: string[],
    public body?: Record<string, any>, // eslint-disable-line @typescript-eslint/no-explicit-any
  ) {
    super(message);
  }
}

const BASE = '/api/v1';

// El access token vive solo en memoria (PLAN-V2 §8.1): nunca en localStorage.
let accessToken: string | null = null;
let onSessionLost: () => void = () => {};

export function setAccessToken(t: string | null) {
  accessToken = t;
}
export function setSessionLostHandler(fn: () => void) {
  onSessionLost = fn;
}

/** Devuelve un access token con al menos 2 minutos de vida, renovándolo si hace falta (contracts.md §2.2). */
export async function freshAccessToken(): Promise<string> {
  const left = accessToken ? tokenSecondsLeft(accessToken) : 0;
  if (left < 120) await refreshSession();
  return accessToken!;
}

function tokenSecondsLeft(jwt: string): number {
  try {
    const payload = JSON.parse(atob(jwt.split('.')[1].replace(/-/g, '+').replace(/_/g, '/')));
    return payload.exp - Date.now() / 1000;
  } catch {
    return 0;
  }
}

function csrfToken(): string {
  const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
  return m ? decodeURIComponent(m[1]) : '';
}

export function hasSessionCookie(): boolean {
  return csrfToken() !== '';
}

async function parse<T>(res: Response): Promise<T> {
  if (res.status === 204) return undefined as T;
  const body = await res.json().catch(() => null);
  if (!res.ok) {
    throw new ApiError(res.status, body?.code ?? 'UNKNOWN', body?.detail ?? res.statusText, body?.fields, body ?? undefined);
  }
  return body as T;
}

// Una sola renovación en vuelo: llamadas concurrentes comparten la misma promesa.
// Imprescindible, porque el servidor trata un refresh repetido como robo de token.
let refreshing: Promise<TokenResponse> | null = null;

export function refreshSession(): Promise<TokenResponse> {
  refreshing ??= fetch(`${BASE}/auth/refresh`, {
    method: 'POST',
    credentials: 'same-origin',
    headers: { 'X-XSRF-TOKEN': csrfToken() },
  })
    .then((r) => parse<TokenResponse>(r))
    .then((t) => {
      accessToken = t.accessToken;
      return t;
    })
    .finally(() => {
      refreshing = null;
    });
  return refreshing;
}

export async function api<T>(path: string, init: RequestInit = {}): Promise<T> {
  const send = () =>
    fetch(`${BASE}${path}`, {
      ...init,
      credentials: 'same-origin',
      headers: {
        // Con FormData el navegador pone el Content-Type (multipart) con su boundary.
        ...(typeof init.body === 'string' ? { 'Content-Type': 'application/json' } : {}),
        ...(accessToken ? { Authorization: `Bearer ${accessToken}` } : {}),
        ...init.headers,
      },
    });

  let res = await send();
  if (res.status === 401 && accessToken) {
    try {
      await refreshSession();
    } catch {
      accessToken = null;
      onSessionLost();
      return parse<T>(res);
    }
    res = await send();
  }
  return parse<T>(res);
}

export const authApi = {
  async login(identifier: string, password: string) {
    const t = await api<TokenResponse>('/auth/login', {
      method: 'POST',
      body: JSON.stringify({ identifier, password }),
    });
    accessToken = t.accessToken;
    return t.user;
  },
  register(username: string, email: string, password: string, inviteCode?: string) {
    return api<UserDto>('/auth/register', {
      method: 'POST',
      body: JSON.stringify({ username, email, password, inviteCode: inviteCode || undefined }),
    });
  },
  async logout() {
    try {
      await api<void>('/auth/logout', { method: 'POST', headers: { 'X-XSRF-TOKEN': csrfToken() } });
    } finally {
      accessToken = null;
    }
  },
  async restore() {
    const t = await refreshSession();
    return t.user;
  },
};
