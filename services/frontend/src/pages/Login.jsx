import { useAuth } from '../hooks/useAuth';
import { Navigate } from 'react-router-dom';
import { api } from '../lib/api';
import { useState } from 'react';
import { Mail, Sparkles, AlertCircle, ShieldCheck, ChevronRight } from 'lucide-react';

export default function Login() {
  const { user, loading, loginWithPassword } = useAuth();
  const [mode, setMode] = useState('email');
  const [accessState, setAccessState] = useState('NONE');
  const [email, setEmail] = useState('');
  const [name, setName] = useState('');
  const [message, setMessage] = useState('');
  const [checking, setChecking] = useState(false);
  const [requestBusy, setRequestBusy] = useState(false);
  const [authing, setAuthing] = useState(null);
  const [error, setError] = useState(null);
  const [adminEmail, setAdminEmail] = useState('');
  const [adminPassword, setAdminPassword] = useState('');
  const [pwBusy, setPwBusy] = useState(false);

  if (loading) return null;
  if (user) return <Navigate to="/" replace />;

  const handleCheckEmail = async (e) => {
    e.preventDefault();
    const value = email.trim();
    if (!value) {
      setError('Ingresá tu email.');
      return;
    }
    setChecking(true);
    setError(null);
    try {
      const { status } = await api.auth.accessStatus(value);
      setEmail(value);
      setAccessState(status);
      if (status === 'APPROVED') setMode('approved');
      else if (status === 'PENDING') setMode('pending');
      else if (status === 'LOCAL') setMode('local');
      else setMode('request');
    } catch (err) {
      setError(err.message || 'No se pudo verificar el acceso.');
    } finally {
      setChecking(false);
    }
  };

  const handleRequestAccess = async (e) => {
    e.preventDefault();
    setRequestBusy(true);
    setError(null);
    try {
      await api.auth.requestAccess(email, name, message);
      setMessage('');
      setMode('sent');
    } catch (err) {
      setError(err.message || 'No se pudo enviar la solicitud.');
    } finally {
      setRequestBusy(false);
    }
  };

  const handleLogin = async (provider) => {
    setAuthing(provider);
    setError(null);
    try {
      const { authUrl } = await api.auth.getOAuthUrl(provider);
      const url = new URL(authUrl);
      if (email) url.searchParams.set('login_hint', email);
      // Persist provider so Callback can complete the OAuth flow for the right provider
      sessionStorage.setItem('oauthProvider', provider);
      // Persist the CSRF state returned in the authUrl; the callback endpoint rejects mismatches
      const state = url.searchParams.get('state');
      if (state) sessionStorage.setItem('oauthState', state);
      else sessionStorage.removeItem('oauthState');
      window.location.href = url.toString();
    } catch (err) {
      console.error('Failed to get auth URL', err);
      setError(
        err.status
          ? `No se pudo iniciar sesión con Google: ${err.message}`
          : 'No se pudo iniciar sesión con Google. Verifica tu conexión e inténtalo de nuevo.'
      );
      setAuthing(null);
    }
  };

  const handlePasswordLogin = async (e) => {
    e.preventDefault();
    setPwBusy(true);
    setError(null);
    try {
      await loginWithPassword(adminEmail.trim(), adminPassword);
    } catch (err) {
      setError(err.message || 'No se pudo iniciar sesión.');
    } finally {
      setPwBusy(false);
    }
  };

  return (
    <div className="min-h-screen flex items-center justify-center bg-primary-50 dark:bg-gray-900 p-4 transition-colors">
      <div className="w-full max-w-md">
        {/* Branding */}
        <div className="text-center mb-8">
          <div className="inline-flex items-center justify-center w-16 h-16 bg-primary-700 rounded-2xl mb-4">
            <Sparkles className="w-8 h-8 text-white" />
          </div>
          <h1 className="text-3xl font-bold text-gray-900 dark:text-gray-100">Email Filter AI</h1>
          <p className="text-gray-600 dark:text-gray-400 mt-2">
            Filtra tus emails con inteligencia artificial
          </p>
        </div>

        <div className="card dark:bg-gray-800 dark:border-gray-700 space-y-3">
          <p className="text-sm text-gray-600 dark:text-gray-400 text-center mb-2">
            Conecta tu cuenta de email para empezar
          </p>

          {error && (
            <div
              role="alert"
              className="flex items-start gap-2 rounded-lg bg-red-50 dark:bg-red-900/30 border border-red-200 dark:border-red-800 px-3 py-2 text-sm text-red-700 dark:text-red-300"
            >
              <AlertCircle className="w-4 h-4 flex-shrink-0 mt-0.5" />
              <span>{error}</span>
            </div>
          )}

          {mode === 'email' && (
            <form onSubmit={handleCheckEmail} className="space-y-2">
              <label htmlFor="google-email" className="block text-sm font-medium text-gray-700 dark:text-gray-300">
                Correo electrónico
              </label>
              <input
                id="google-email"
                className="input"
                type="email"
                required
                placeholder="nombre@empresa.com"
                aria-label="Email de Google"
                value={email}
                onChange={(e) => setEmail(e.target.value)}
              />
              <button type="submit" disabled={checking} className="btn-primary w-full text-sm">
                {checking ? 'Verificando…' : 'Continuar'}
              </button>
              <p className="text-xs text-gray-500 dark:text-gray-400 text-center">
                Si todavía no tenés acceso, vas a poder solicitar permiso al administrador.
              </p>
            </form>
          )}

          {mode === 'approved' && (
            <>
              <p className="text-sm text-gray-600 dark:text-gray-400 text-center">
                Tu cuenta está aprobada. Iniciá sesión con Google para conectar tu Gmail.
              </p>
              <button
                onClick={() => handleLogin('google')}
                disabled={authing === 'google'}
                className="w-full flex items-center gap-3 text-left px-4 py-3 rounded-xl border border-gray-200 dark:border-gray-600 bg-white dark:bg-gray-700 transition-colors duration-200 hover:border-red-300 dark:hover:border-red-700 disabled:opacity-60 disabled:cursor-not-allowed"
              >
                <div className="w-10 h-10 rounded-lg flex items-center justify-center flex-shrink-0 bg-red-50 dark:bg-red-900/30 text-red-600 dark:text-red-400">
                  {authing === 'google' ? (
                    <div className="animate-spin rounded-full h-5 w-5 border-b-2 border-current" />
                  ) : (
                    <Mail className="w-5 h-5" />
                  )}
                </div>
                <div className="flex-1 min-w-0">
                  <div className="text-sm font-medium text-gray-900 dark:text-gray-100">
                    Continuar con Google
                  </div>
                  <div className="text-xs text-gray-500 dark:text-gray-400 truncate">
                    Conecta tu cuenta de Gmail
                  </div>
                </div>
                <ChevronRight className="w-4 h-4 text-gray-400 flex-shrink-0" />
              </button>
              <button
                type="button"
                onClick={() => setMode('email')}
                className="w-full text-xs text-gray-500 dark:text-gray-400 hover:text-gray-800 dark:hover:text-gray-200"
              >
                Usar otro email
              </button>
            </>
          )}

          {mode === 'pending' && (
            <div className="space-y-2 text-center">
              <p className="text-sm text-gray-700 dark:text-gray-300">
                Tu solicitud está pendiente de aprobación.
              </p>
              <p className="text-xs text-gray-500 dark:text-gray-400">
                El administrador revisará {email}.
              </p>
              <button
                type="button"
                onClick={() => setMode('request')}
                className="btn-primary w-full text-sm"
              >
                Actualizar mensaje
              </button>
              <button
                type="button"
                onClick={() => setMode('email')}
                className="w-full text-xs text-gray-500 dark:text-gray-400 hover:text-gray-800 dark:hover:text-gray-200"
              >
                Usar otro email
              </button>
            </div>
          )}

          {mode === 'request' && (
            <form onSubmit={handleRequestAccess} className="space-y-2">
              {accessState === 'REJECTED' && (
                <p className="text-sm text-amber-700 dark:text-amber-400">
                  Tu solicitud fue rechazada. Podés enviar una nueva.
                </p>
              )}
              {accessState === 'INACTIVE' && (
                <p className="text-sm text-amber-700 dark:text-amber-400">
                  Tu cuenta está desactivada. Podés pedir que la revisen.
                </p>
              )}
              <p className="text-sm text-gray-700 dark:text-gray-300">
                Solicitar acceso para <span className="font-medium">{email}</span>
              </p>
              <input
                className="input"
                type="text"
                placeholder="Tu nombre (opcional)"
                aria-label="Nombre"
                value={name}
                onChange={(e) => setName(e.target.value)}
              />
              <textarea
                className="input"
                required
                rows={3}
                maxLength={1000}
                placeholder="Describa el motivo de su solicitud..."
                aria-label="Mensaje para el administrador"
                value={message}
                onChange={(e) => setMessage(e.target.value)}
              />
              <button type="submit" disabled={requestBusy} className="btn-primary w-full text-sm">
                {requestBusy ? 'Enviando…' : 'Enviar solicitud'}
              </button>
              <button
                type="button"
                onClick={() => setMode('email')}
                className="w-full text-xs text-gray-500 dark:text-gray-400 hover:text-gray-800 dark:hover:text-gray-200"
              >
                Usar otro email
              </button>
            </form>
          )}

          {mode === 'sent' && (
            <div className="space-y-2 text-center">
              <p className="text-sm text-gray-700 dark:text-gray-300">
                Solicitud enviada. El administrador la revisará y te avisará por email.
              </p>
              <button
                type="button"
                onClick={() => setMode('email')}
                className="btn-primary w-full text-sm"
              >
                Volver
              </button>
            </div>
          )}

          {mode === 'local' && (
            <div className="space-y-2 text-center">
              <p className="text-sm text-gray-700 dark:text-gray-300">
                Esta cuenta se ingresa con el acceso superadmin de abajo.
              </p>
              <button
                type="button"
                onClick={() => setMode('email')}
                className="w-full text-xs text-gray-500 dark:text-gray-400 hover:text-gray-800 dark:hover:text-gray-200"
              >
                Volver
              </button>
            </div>
          )}

          <form onSubmit={handlePasswordLogin} className="space-y-2 pt-3 border-t border-gray-200 dark:border-gray-600">
            <p className="text-xs text-gray-500 dark:text-gray-400 text-center">Acceso superadmin</p>
            <input
              className="input"
              type="email"
              required
              placeholder="Email"
              aria-label="Email superadmin"
              value={adminEmail}
              onChange={(e) => setAdminEmail(e.target.value)}
            />
            <input
              className="input"
              type="password"
              required
              placeholder="Contraseña"
              aria-label="Contraseña superadmin"
              value={adminPassword}
              onChange={(e) => setAdminPassword(e.target.value)}
            />
            <button type="submit" disabled={pwBusy} className="btn-primary w-full text-sm">
              {pwBusy ? 'Entrando…' : 'Entrar como superadmin'}
            </button>
          </form>
        </div>

        <div className="flex items-center justify-center gap-1.5 text-xs text-gray-500 dark:text-gray-500 mt-6">
          <ShieldCheck className="w-3.5 h-3.5 flex-shrink-0" />
          <span>Al iniciar sesión, autorizas a la app a leer y gestionar tus emails.</span>
        </div>
      </div>
    </div>
  );
}
