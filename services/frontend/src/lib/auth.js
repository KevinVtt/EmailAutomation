// Sesión por pestaña.
//
// Antes los tokens vivían en localStorage, que es compartido por todas las pestañas del
// mismo navegador: si en otra pestaña entraba otra cuenta, pisaba los tokens y la primera
// pestaña pasaba a hablar con el backend como el segundo usuario (o lo sacaba al login).
//
// Ahora cada pestaña guarda su sesión en sessionStorage, así que puede haber varias cuentas
// abiertas a la vez sin interferirse. localStorage queda solo como "último login": una
// pestaña nueva (sin sesión propia) arranca una única vez con ese login, para no pedir
// iniciar sesión cada vez que se abre un link en otra pestaña.

const KEYS = ['accessToken', 'refreshToken', 'user'];
const SEEDED = 'authSeeded';

function userIdOf(raw) {
  try {
    return raw ? JSON.parse(raw)?.id ?? null : null;
  } catch {
    return null;
  }
}

// Solo la primera vez en la vida de la pestaña: después de un logout no se vuelve a
// heredar el login de otra pestaña (eso era justamente el cruce de cuentas).
function ensureSeeded() {
  if (sessionStorage.getItem(SEEDED)) return;
  sessionStorage.setItem(SEEDED, '1');
  if (sessionStorage.getItem('accessToken')) return;
  const access = localStorage.getItem('accessToken');
  if (!access) return;
  for (const key of KEYS) {
    const value = localStorage.getItem(key);
    if (value !== null) sessionStorage.setItem(key, value);
  }
}

// localStorage pertenece a esta pestaña si guarda el mismo usuario (o no guarda ninguno).
function sharedBelongsToThisTab() {
  const shared = localStorage.getItem('user');
  return !shared || userIdOf(shared) === userIdOf(sessionStorage.getItem('user'));
}

export function getAccessToken() {
  ensureSeeded();
  return sessionStorage.getItem('accessToken');
}

export function getRefreshToken() {
  ensureSeeded();
  return sessionStorage.getItem('refreshToken');
}

// Tokens renovados por /api/auth/refresh: son de esta pestaña. El "último login" solo se
// actualiza si es del mismo usuario, para no mezclar tokens de una cuenta con el user de otra.
export function setTokens(accessToken, refreshToken) {
  ensureSeeded();
  const updateShared = sharedBelongsToThisTab();
  sessionStorage.setItem('accessToken', accessToken);
  sessionStorage.setItem('refreshToken', refreshToken);
  if (updateShared) {
    localStorage.setItem('accessToken', accessToken);
    localStorage.setItem('refreshToken', refreshToken);
  }
}

export function getStoredAuth() {
  try {
    ensureSeeded();
    const accessToken = sessionStorage.getItem('accessToken');
    const refreshToken = sessionStorage.getItem('refreshToken');
    const user = sessionStorage.getItem('user');

    if (accessToken && user) {
      return {
        accessToken,
        refreshToken,
        user: JSON.parse(user),
      };
    }
  } catch (e) {
    console.error('Failed to parse stored auth data:', e);
    clearAuth();
  }
  return null;
}

export function storeAuth(authResponse, provider) {
  ensureSeeded();
  const user = JSON.stringify({
    id: authResponse.userId,
    email: authResponse.email,
    name: authResponse.name,
    avatarUrl: authResponse.avatarUrl,
    provider,
    role: authResponse.role || 'USER',
    isSuperAdmin: Boolean(authResponse.isSuperAdmin),
  });
  for (const storage of [sessionStorage, localStorage]) {
    storage.setItem('accessToken', authResponse.accessToken);
    storage.setItem('refreshToken', authResponse.refreshToken);
    storage.setItem('user', user);
  }
}

export function clearAuth() {
  ensureSeeded();
  // El "último login" se borra solo si es de esta misma cuenta: cerrar sesión en una
  // pestaña no debe tocar la sesión de otra cuenta abierta en otra pestaña.
  if (sharedBelongsToThisTab()) {
    KEYS.forEach((key) => localStorage.removeItem(key));
  }
  KEYS.forEach((key) => sessionStorage.removeItem(key));
  // sessionStorage es por pestaña, no por usuario: si queda la bandera, la
  // segunda cuenta que entra no auto-sincroniza y ve la bandeja vacía.
  sessionStorage.removeItem('autoSynced');
  sessionStorage.removeItem('oauthState');
  sessionStorage.removeItem('oauthProvider');
}
