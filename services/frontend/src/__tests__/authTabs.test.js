import { describe, it, expect, vi, afterEach } from 'vitest';
import { getStoredAuth, storeAuth, clearAuth, getAccessToken, setTokens } from '../lib/auth';
import { api } from '../lib/api';

// jsdom tiene una sola "pestaña": otra pestaña se simula escribiendo en localStorage
// (lo único compartido entre pestañas) y una pestaña nueva, vaciando sessionStorage.
const auth = (id, token) => ({
  userId: id,
  email: `${id}@example.com`,
  name: id,
  accessToken: `access-${token}`,
  refreshToken: `refresh-${token}`,
});

function loginInOtherTab(id, token) {
  localStorage.setItem('accessToken', `access-${token}`);
  localStorage.setItem('refreshToken', `refresh-${token}`);
  localStorage.setItem('user', JSON.stringify({ id, email: `${id}@example.com` }));
}

function openNewTab() {
  sessionStorage.clear();
}

describe('sesión por pestaña', () => {
  afterEach(() => {
    localStorage.clear();
    vi.restoreAllMocks();
  });

  it('un login en otra pestaña no pisa la sesión de esta', () => {
    storeAuth(auth('ana', 'A'), 'google');
    loginInOtherTab('beto', 'B');

    expect(getAccessToken()).toBe('access-A');
    expect(getStoredAuth().user.id).toBe('ana');
  });

  it('una pestaña nueva arranca con el último login', () => {
    storeAuth(auth('ana', 'A'), 'google');
    openNewTab();

    expect(getAccessToken()).toBe('access-A');
  });

  it('tras cerrar sesión no hereda la cuenta de otra pestaña', () => {
    storeAuth(auth('ana', 'A'), 'google');
    loginInOtherTab('beto', 'B');

    clearAuth();

    expect(getAccessToken()).toBeNull();
    expect(getStoredAuth()).toBeNull();
  });

  it('cerrar sesión en una pestaña no borra el login de otra cuenta', () => {
    storeAuth(auth('ana', 'A'), 'google');
    loginInOtherTab('beto', 'B');

    clearAuth();

    expect(localStorage.getItem('accessToken')).toBe('access-B');
  });

  it('cerrar sesión borra el último login si es de la misma cuenta', () => {
    storeAuth(auth('ana', 'A'), 'google');
    clearAuth();

    expect(localStorage.getItem('accessToken')).toBeNull();
  });

  it('renovar tokens no mezcla el último login de otra cuenta', () => {
    storeAuth(auth('ana', 'A'), 'google');
    loginInOtherTab('beto', 'B');

    setTokens('access-A2', 'refresh-A2');

    expect(getAccessToken()).toBe('access-A2');
    expect(localStorage.getItem('accessToken')).toBe('access-B');
  });

  it('renovar tokens actualiza el último login de la misma cuenta', () => {
    storeAuth(auth('ana', 'A'), 'google');
    setTokens('access-A2', 'refresh-A2');

    expect(localStorage.getItem('accessToken')).toBe('access-A2');
  });

  it('las peticiones usan el token de esta pestaña aunque otra cuenta entre', async () => {
    storeAuth(auth('ana', 'A'), 'google');
    loginInOtherTab('beto', 'B');
    global.fetch = vi.fn().mockResolvedValue({
      ok: true,
      status: 200,
      headers: new Headers({ 'content-type': 'application/json' }),
      json: () => Promise.resolve({ content: [] }),
      text: () => Promise.resolve('{"content":[]}'),
    });

    await api.emails.list(0, 20);

    expect(global.fetch.mock.calls[0][1].headers.Authorization).toBe('Bearer access-A');
  });
});
