import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { BrowserRouter } from 'react-router-dom';
import { AuthContext } from '../context/AuthContext';
import Login from '../pages/Login';

const AUTH_URL = 'https://accounts.google.com/o/oauth2/v2/auth?client_id=abc&state=csrf-state-1';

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

function mockAuthFetch({ status = 'APPROVED', authUrl = AUTH_URL } = {}) {
  global.fetch = vi.fn().mockImplementation(async (url) => {
    const u = String(url);
    if (u.includes('/api/auth/access-status')) return jsonResponse({ status });
    if (u.includes('/api/auth/request-access')) return jsonResponse({ status: 'PENDING' });
    if (u.includes('/api/auth/oauth2/')) return jsonResponse({ authUrl });
    return jsonResponse({});
  });
}

function renderWithProviders(ui) {
  return render(
    <AuthContext.Provider value={mockAuthContext}>
      <BrowserRouter>{ui}</BrowserRouter>
    </AuthContext.Provider>
  );
}

async function goToGoogleButton(email = 'test@example.com') {
  fireEvent.change(screen.getByLabelText('Email de Google'), { target: { value: email } });
  fireEvent.click(screen.getByText('Continuar'));
  return screen.findByText(/Continuar con Google/i);
}

describe('Login page', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    localStorage.clear();
    sessionStorage.clear();
    mockAuthFetch();
    window.open = vi.fn();
    Object.defineProperty(window, 'location', {
      value: { href: '' },
      writable: true,
    });
  });

  it('asks for the email first and does not offer Outlook', () => {
    renderWithProviders(<Login />);
    expect(screen.getByLabelText('Email de Google')).toBeTruthy();
    expect(screen.getByText('Continuar')).toBeTruthy();
    expect(screen.queryByText(/Continuar con Outlook/i)).toBeNull();
  });

  it('redirects to Google OAuth URL with login_hint and stores the CSRF state', async () => {
    renderWithProviders(<Login />);

    await goToGoogleButton();
    fireEvent.click(screen.getByText(/Continuar con Google/i).closest('button'));

    await waitFor(() => {
      expect(window.location.href).toBe(
        'https://accounts.google.com/o/oauth2/v2/auth?client_id=abc&state=csrf-state-1&login_hint=test%40example.com'
      );
    });
    expect(sessionStorage.getItem('oauthState')).toBe('csrf-state-1');
  });

  it('shows the pending message for a pending request', async () => {
    mockAuthFetch({ status: 'PENDING' });
    renderWithProviders(<Login />);

    fireEvent.change(screen.getByLabelText('Email de Google'), { target: { value: 'pend@example.com' } });
    fireEvent.click(screen.getByText('Continuar'));

    expect(await screen.findByText(/Tu solicitud está pendiente de aprobación/i)).toBeTruthy();
  });

  it('sends the access request with email, name and message', async () => {
    mockAuthFetch({ status: 'NONE' });
    renderWithProviders(<Login />);

    fireEvent.change(screen.getByLabelText('Email de Google'), { target: { value: 'nuevo@example.com' } });
    fireEvent.click(screen.getByText('Continuar'));

    await screen.findByText(/Solicitar acceso para/i);
    fireEvent.change(screen.getByLabelText('Nombre'), { target: { value: 'Nuevo' } });
    fireEvent.change(screen.getByLabelText('Mensaje para el administrador'), {
      target: { value: 'Necesito acceso' },
    });
    fireEvent.click(screen.getByText('Enviar solicitud'));

    expect(await screen.findByText(/Solicitud enviada/i)).toBeTruthy();
    const call = global.fetch.mock.calls.find(([url]) => String(url).includes('/api/auth/request-access'));
    expect(JSON.parse(call[1].body)).toEqual({
      email: 'nuevo@example.com',
      name: 'Nuevo',
      message: 'Necesito acceso',
    });
  });

  it('points the superadmin email to the local form', async () => {
    mockAuthFetch({ status: 'LOCAL' });
    renderWithProviders(<Login />);

    fireEvent.change(screen.getByLabelText('Email de Google'), { target: { value: 'aura@admin.com' } });
    fireEvent.click(screen.getByText('Continuar'));

    expect(await screen.findByText(/acceso superadmin de abajo/i)).toBeTruthy();
  });

  it('logs in the superadmin with email and password', async () => {
    mockAuthContext.loginWithPassword.mockResolvedValue({});
    renderWithProviders(<Login />);

    fireEvent.change(screen.getByLabelText('Email superadmin'), { target: { value: ' aura@admin.com ' } });
    fireEvent.change(screen.getByLabelText('Contraseña superadmin'), { target: { value: 'admin' } });
    fireEvent.click(screen.getByText('Entrar como superadmin'));

    await waitFor(() =>
      expect(mockAuthContext.loginWithPassword).toHaveBeenCalledWith('aura@admin.com', 'admin')
    );
  });

  it('shows the error when the superadmin credentials are wrong', async () => {
    mockAuthContext.loginWithPassword.mockRejectedValue(new Error('Credenciales inválidas.'));
    renderWithProviders(<Login />);

    fireEvent.change(screen.getByLabelText('Email superadmin'), { target: { value: 'aura@admin.com' } });
    fireEvent.change(screen.getByLabelText('Contraseña superadmin'), { target: { value: 'mala' } });
    fireEvent.click(screen.getByText('Entrar como superadmin'));

    expect(await screen.findByText('Credenciales inválidas.')).toBeTruthy();
  });
});
