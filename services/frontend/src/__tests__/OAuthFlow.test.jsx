import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { AuthContext } from '../context/AuthContext';
import Login from '../pages/Login';
import Callback from '../pages/Callback';

const mockAuthContext = (loginMock) => ({
  user: null,
  loading: false,
  login: loginMock,
  logout: () => {},
});

function jsonResponse(data) {
  return {
    ok: true,
    status: 200,
    headers: new Headers({ 'content-type': 'application/json' }),
    text: () => Promise.resolve(JSON.stringify(data)),
  };
}

function renderLogin(loginMock = vi.fn()) {
  return render(
    <AuthContext.Provider value={mockAuthContext(loginMock)}>
      <MemoryRouter>
        <Login />
      </MemoryRouter>
    </AuthContext.Provider>
  );
}

function renderCallback(loginMock, initialEntry = '/auth/callback?code=test-code') {
  return render(
    <AuthContext.Provider value={mockAuthContext(loginMock)}>
      <MemoryRouter initialEntries={[initialEntry]}>
        <Callback />
      </MemoryRouter>
    </AuthContext.Provider>
  );
}

describe('OAuth flow provider persistence', () => {
  const AUTH_URL =
    'https://login.microsoftonline.com/oauth2/v2/authorize?client_id=abc&state=csrf-state-123';

  beforeEach(() => {
    sessionStorage.clear();
    localStorage.clear();
    global.fetch = vi.fn().mockImplementation(async (url) => {
      if (String(url).includes('/api/auth/access-status')) return jsonResponse({ status: 'APPROVED' });
      return jsonResponse({ authUrl: AUTH_URL });
    });
    Object.defineProperty(window, 'location', {
      value: { href: '' },
      writable: true,
    });
  });

  describe('Login', () => {
    it('does not offer Outlook while it is parked', () => {
      renderLogin();

      expect(screen.queryByText(/Continuar con Outlook/i)).toBeNull();
    });

    it('saves google and the OAuth state to sessionStorage before redirecting', async () => {
      renderLogin();

      fireEvent.change(screen.getByLabelText('Email de Google'), { target: { value: 'test@example.com' } });
      fireEvent.click(screen.getByText('Continuar'));
      await screen.findByText(/Continuar con Google/i);
      fireEvent.click(screen.getByText(/Continuar con Google/i).closest('button'));

      await waitFor(() => {
        expect(window.location.href).toContain('state=csrf-state-123');
      });
      expect(window.location.href).toContain('login_hint=test%40example.com');
      expect(sessionStorage.getItem('oauthProvider')).toBe('google');
      expect(sessionStorage.getItem('oauthState')).toBe('csrf-state-123');
    });
  });

  describe('Callback', () => {
    it('uses provider and state from sessionStorage and clears them after login', async () => {
      sessionStorage.setItem('oauthProvider', 'outlook');
      sessionStorage.setItem('oauthState', 'csrf-state-123');
      const loginMock = vi.fn().mockResolvedValue({ userId: '1' });

      renderCallback(loginMock);

      await waitFor(() => {
        expect(loginMock).toHaveBeenCalledWith('outlook', 'test-code', 'csrf-state-123');
      });
      expect(sessionStorage.getItem('oauthProvider')).toBeNull();
      expect(sessionStorage.getItem('oauthState')).toBeNull();
    });

    it('falls back to provider from URL param when sessionStorage is empty', async () => {
      sessionStorage.setItem('oauthState', 'csrf-state-123');
      const loginMock = vi.fn().mockResolvedValue({ userId: '1' });

      renderCallback(loginMock, '/auth/callback?code=test-code&provider=outlook');

      await waitFor(() => {
        expect(loginMock).toHaveBeenCalledWith('outlook', 'test-code', 'csrf-state-123');
      });
    });

    it('falls back to google with warning when no provider in sessionStorage or URL', async () => {
      const warnSpy = vi.spyOn(console, 'warn').mockImplementation(() => {});
      const loginMock = vi.fn().mockResolvedValue({ userId: '1' });

      renderCallback(loginMock);

      await waitFor(() => {
        expect(loginMock).toHaveBeenCalledWith('google', 'test-code', null);
      });
      expect(warnSpy).toHaveBeenCalled();
      warnSpy.mockRestore();
    });
  });
});