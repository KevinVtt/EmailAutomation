import { createContext, useState, useEffect, useCallback } from 'react';
import { getStoredAuth, storeAuth, clearAuth } from '../lib/auth';
import { api } from '../lib/api';
import { disconnectWebSocket } from '../lib/websocket';

export const AuthContext = createContext(null);

export function AuthProvider({ children }) {
  const [user, setUser] = useState(null);
  const [loading, setLoading] = useState(true);

  useEffect(() => {
    const auth = getStoredAuth();
    if (auth) {
      setUser(auth.user);
    }
    setLoading(false);
  }, []);

  const applySession = useCallback((response, provider) => {
    storeAuth(response, provider);
    setUser({
      id: response.userId,
      email: response.email,
      name: response.name,
      avatarUrl: response.avatarUrl,
      provider,
      role: response.role || 'USER',
      isSuperAdmin: Boolean(response.isSuperAdmin),
    });
  }, []);

  const login = useCallback(async (provider, authorizationCode, state) => {
    const response = await api.auth.callback(provider, authorizationCode, state);
    applySession(response, provider);
    return response;
  }, [applySession]);

  // El superadmin entra sin OAuth: provider vacío para que no se dispare un sync de correo.
  const loginWithPassword = useCallback(async (email, password) => {
    const response = await api.auth.login(email, password);
    applySession(response, '');
    return response;
  }, [applySession]);

  const logout = useCallback(() => {
    clearAuth();
    disconnectWebSocket();
    setUser(null);
  }, []);

  useEffect(() => {
    const handleUnauthorized = () => logout();
    window.addEventListener('auth:unauthorized', handleUnauthorized);
    return () => window.removeEventListener('auth:unauthorized', handleUnauthorized);
  }, [logout]);

  return (
    <AuthContext.Provider value={{ user, loading, login, loginWithPassword, logout }}>
      {children}
    </AuthContext.Provider>
  );
}
