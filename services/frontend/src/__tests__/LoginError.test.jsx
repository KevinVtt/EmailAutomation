import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { MemoryRouter } from 'react-router-dom';
import { AuthContext } from '../context/AuthContext';
import Login from '../pages/Login';

const mockAuthContext = {
  user: null,
  loading: false,
  login: async () => {},
  loginWithPassword: vi.fn(),
  logout: () => {},
};

function jsonResponse(data, status = 200) {
  return {
    ok: status >= 200 && status < 300,
    status,
    headers: new Headers({ 'content-type': 'application/json' }),
    text: () => Promise.resolve(JSON.stringify(data)),
  };
}

function renderLogin() {
  return render(
    <AuthContext.Provider value={mockAuthContext}>
      <MemoryRouter>
        <Login />
      </MemoryRouter>
    </AuthContext.Provider>
  );
}

async function goToGoogleButton() {
  fireEvent.change(screen.getByLabelText('Email de Google'), { target: { value: 'test@example.com' } });
  fireEvent.click(screen.getByText('Continuar'));
  return screen.findByText(/Continuar con Google/i);
}

describe('Login OAuth error handling', () => {
  beforeEach(() => {
    sessionStorage.clear();
    localStorage.clear();
    Object.defineProperty(window, 'location', {
      value: { href: '' },
      writable: true,
    });
  });

  it('shows a clear error message when the OAuth URL fetch fails', async () => {
    global.fetch = vi.fn().mockImplementation(async (url) => {
      if (String(url).includes('/api/auth/access-status')) return jsonResponse({ status: 'APPROVED' });
      throw new Error('Network error');
    });
    renderLogin();

    await goToGoogleButton();
    fireEvent.click(screen.getByText(/Continuar con Google/i).closest('button'));

    expect(await screen.findByRole('alert')).toBeTruthy();
    expect(screen.getByText(/No se pudo iniciar sesión con Google/i)).toBeTruthy();
  });

  it('muestra el motivo del backend cuando el proveedor no está configurado', async () => {
    global.fetch = vi.fn().mockImplementation(async (url) => {
      if (String(url).includes('/api/auth/access-status')) return jsonResponse({ status: 'APPROVED' });
      return jsonResponse({ error: 'google no está configurado: falta un client id real en .env' }, 400);
    });
    renderLogin();

    await goToGoogleButton();
    fireEvent.click(screen.getByText(/Continuar con Google/i).closest('button'));

    expect(await screen.findByText(/google no está configurado/i)).toBeTruthy();
  });

  it('clears the error and redirects when a retry succeeds', async () => {
    let oauthCalls = 0;
    global.fetch = vi.fn().mockImplementation(async (url) => {
      if (String(url).includes('/api/auth/access-status')) return jsonResponse({ status: 'APPROVED' });
      oauthCalls += 1;
      if (oauthCalls === 1) throw new Error('Network error');
      return jsonResponse({ authUrl: 'https://accounts.google.com/?state=csrf-retry' });
    });
    renderLogin();

    await goToGoogleButton();
    const googleBtn = screen.getByText(/Continuar con Google/i).closest('button');
    fireEvent.click(googleBtn);
    expect(await screen.findByRole('alert')).toBeTruthy();

    // Second attempt succeeds → error cleared, redirect happens, state stored
    fireEvent.click(googleBtn);

    await waitFor(() => {
      expect(window.location.href).toBe(
        'https://accounts.google.com/?state=csrf-retry&login_hint=test%40example.com'
      );
    });
    expect(sessionStorage.getItem('oauthState')).toBe('csrf-retry');
    expect(screen.queryByRole('alert')).toBeNull();
  });
});
