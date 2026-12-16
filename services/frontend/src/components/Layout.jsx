import { useCallback, useEffect, useRef, useState } from 'react';
import { NavLink, Outlet } from 'react-router-dom';
import { useAuth } from '../hooks/useAuth';
import { useWebSocket } from '../hooks/useWebSocket';
import { useTheme } from '../context/ThemeContext';
import { api } from '../lib/api';
import {
  Sparkles, LogOut, Mail, Sun, Moon, Pencil, ShieldCheck, Loader2,
  LayoutDashboard, Inbox, Star, ShieldAlert, Send, Settings, Users, Trash2, AlertTriangle,
} from 'lucide-react';
import clsx from 'clsx';
import { formatEta, formatEtaSeconds } from '../lib/syncEta';
import AssistantPanel from './assistant/AssistantPanel';
import ComposeForm from './assistant/ComposeForm';
import { ScreenScopeProvider } from '../context/ScreenScopeContext';
import { getAccessToken } from '../lib/auth';

// Cada cuánto se busca correo nuevo en segundo plano mientras la app está abierta.
const SYNC_INTERVAL_MS = 120000;
// Intervalo y foco pueden coincidir: sin esto salían dos POST /api/emails/sync.
let syncInFlight = false;

// La barra global no debe parpadear en los incrementales que duran menos de un segundo.
const SYNC_BAR_MIN_MS = 800;

function lastSyncDuration(mode) {
  const value = Number(sessionStorage.getItem(`syncDurationMs:${mode}`));
  return Number.isFinite(value) && value > 0 ? value : null;
}

// counterKey: campo de /api/emails/stats con los no leídos de esa carpeta.
const NAV_ITEMS = [
  { to: '/', label: 'Dashboard', icon: LayoutDashboard, end: true },
  { to: '/inbox', label: 'Bandeja de entrada', icon: Inbox, counterKey: 'unread' },
  { to: '/important', label: 'Importantes', icon: AlertTriangle, counterKey: 'importantUnread' },
  { to: '/starred', label: 'Destacados', icon: Star },
  { to: '/spam', label: 'Spam', icon: ShieldAlert, counterKey: 'spamUnread' },
  { to: '/sent', label: 'Enviados', icon: Send },
  { to: '/trash', label: 'Papelera', icon: Trash2, counterKey: 'trashUnread' },
  { to: '/contacts', label: 'Contactos', icon: Users },
  { to: '/admin', label: 'Administración', icon: ShieldCheck, adminOnly: true },
  { to: '/settings', label: 'Configuración', icon: Settings },
];

export default function Layout() {
  const { user, logout } = useAuth();
  const { theme, toggleTheme } = useTheme();
  const [composing, setComposing] = useState(false);
  const [counts, setCounts] = useState({});
  // Barra global de sincronización: { mode, current, total, startedAt } | null.
  const [sync, setSync] = useState(null);
  const [clock, setClock] = useState(Date.now());
  const syncRef = useRef(null);
  syncRef.current = sync;
  const syncStartRef = useRef(0);
  const syncBaselineRef = useRef(null);
  const syncHideTimerRef = useRef(null);

  const startSyncBar = useCallback((mode) => {
    if (syncRef.current) return;
    clearTimeout(syncHideTimerRef.current);
    const now = Date.now();
    syncStartRef.current = now;
    syncBaselineRef.current = null;
    setClock(now);
    setSync({ mode, current: 0, total: 0, startedAt: now });
  }, []);

  const attachSyncBar = useCallback((lastSync) => {
    if (syncRef.current) return;
    const mode = lastSync?.mode === 'full' ? 'full' : 'incremental';
    startSyncBar(mode);
    if (mode === 'full' && lastSync?.total > 0) {
      const current = lastSync.fetched || 0;
      syncBaselineRef.current = { time: Date.now(), current };
      setSync((prev) => (prev ? { ...prev, current, total: lastSync.total } : prev));
    }
  }, [startSyncBar]);

  const updateSyncBar = useCallback((current, total) => {
    if (!syncRef.current) startSyncBar('full');
    if (total > 0 && !syncBaselineRef.current) {
      syncBaselineRef.current = { time: Date.now(), current };
    }
    setSync((prev) => (prev ? { ...prev, current, total } : prev));
  }, [startSyncBar]);

  const finishSyncBar = useCallback(() => {
    const current = syncRef.current;
    if (!current) return;
    const elapsed = Date.now() - syncStartRef.current;
    sessionStorage.setItem(`syncDurationMs:${current.mode}`, String(elapsed));
    syncRef.current = null;
    clearTimeout(syncHideTimerRef.current);
    const wait = Math.max(SYNC_BAR_MIN_MS - elapsed, 0);
    if (wait === 0) setSync(null);
    else syncHideTimerRef.current = setTimeout(() => setSync(null), wait);
  }, []);

  const checkRunningSync = useCallback(() => {
    api.emails.syncStatus()
      .then((status) => { if (status?.syncing) attachSyncBar(status.lastSync); })
      .catch(() => {});
  }, [attachSyncBar]);

  useEffect(() => {
    if (!sync) return;
    const id = setInterval(() => setClock(Date.now()), 1000);
    return () => clearInterval(id);
  }, [sync]);

  useEffect(() => { checkRunningSync(); }, [checkRunningSync]);

  const loadCounts = useCallback(() => {
    api.emails.stats().then(setCounts).catch(() => {});
  }, []);

  useEffect(() => { loadCounts(); }, [loadCounts]);

  useWebSocket(getAccessToken(), {
    onNotifications: (data) => {
      if (data?.type !== 'notification') return;
      const msg = data.message;
      if (typeof msg === 'string' && msg.startsWith('sync_started:')) {
        startSyncBar(msg.endsWith('full') ? 'full' : 'incremental');
      } else if (msg === 'sync_complete') {
        finishSyncBar();
      } else if (typeof msg === 'string' && msg.startsWith('sync_progress:')) {
        const parts = msg.split(':');
        updateSyncBar(parseInt(parts[1], 10) || 0, parseInt(parts[2], 10) || 0);
      } else if (typeof msg === 'string' && msg.startsWith('sync_error')) {
        finishSyncBar();
      }
      if (['sync_complete', 'emails_changed'].includes(msg)) loadCounts();
    },
    onConnect: checkRunningSync,
  });

  // El Dashboard sincroniza una vez por sesión; acá corre un sync de fondo en
  // todas las páginas para que el correo nuevo no dependa de apretar nada.
  useEffect(() => {
    if (!user?.provider) return;

    const syncNow = async () => {
      if (syncInFlight) return;
      syncInFlight = true;
      try {
        const status = await api.emails.syncStatus();
        if (status?.syncing) attachSyncBar(status.lastSync);
        else await api.emails.sync(user.provider);
      } catch {
        // Poll de fondo: si falla, el próximo intento lo resuelve.
      } finally {
        syncInFlight = false;
      }
    };

    const interval = setInterval(() => {
      if (document.visibilityState === 'visible') syncNow();
    }, SYNC_INTERVAL_MS);
    window.addEventListener('focus', syncNow);

    return () => {
      clearInterval(interval);
      window.removeEventListener('focus', syncNow);
    };
  }, [user?.provider, attachSyncBar]);

  const syncPercent = sync && sync.total > 0
    ? Math.min(Math.round((sync.current / sync.total) * 100), 100)
    : null;
  let syncEta = null;
  if (sync) {
    if (sync.total > 0) {
      const base = syncBaselineRef.current;
      if (base && sync.current > base.current) {
        const elapsedMin = (clock - base.time) / 60000;
        if (elapsedMin >= 1) {
          syncEta = formatEta(Math.ceil(((sync.total - sync.current) * elapsedMin) / (sync.current - base.current)));
        }
      }
    } else {
      // Incremental sin total: se estima con la duración del sync anterior del mismo tipo.
      const last = lastSyncDuration(sync.mode);
      if (last) syncEta = formatEtaSeconds(last - (clock - sync.startedAt));
    }
  }
  const syncLabel = sync?.mode === 'full'
    ? (syncPercent === 100 ? 'Guardando correos…' : syncPercent != null ? 'Descargando historial…' : 'Preparando descarga…')
    : 'Buscando correos nuevos…';

  return (
    <ScreenScopeProvider>
      <div className="min-h-screen flex flex-col bg-primary-50 dark:bg-gray-900 transition-colors">
      <header className="bg-white dark:bg-gray-800 border-b border-primary-200 dark:border-gray-700 sticky top-0 z-50 transition-colors">
        <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8">
          <div className="flex items-center justify-between h-16">
            <div className="flex items-center gap-2">
              <Sparkles className="w-6 h-6 text-accent-600" />
              <span className="font-bold text-lg text-gray-900 dark:text-gray-100">EmailFilter AI</span>
            </div>

            <div className="flex items-center gap-4">
              <div className="flex items-center gap-2">
                <div className="w-8 h-8 relative">
                  <div className="w-8 h-8 rounded-full bg-primary-100 dark:bg-primary-900/40 flex items-center justify-center">
                    <Mail className="w-4 h-4 text-primary-600 dark:text-primary-400" />
                  </div>
                  {user?.avatarUrl && (
                    <img
                      src={user.avatarUrl}
                      alt=""
                      referrerPolicy="no-referrer"
                      className="w-8 h-8 rounded-full absolute inset-0"
                      onError={(e) => { e.currentTarget.style.display = 'none'; }}
                    />
                  )}
                </div>
                <span className="text-sm text-gray-700 dark:text-gray-300 hidden sm:block">
                  {user?.name || user?.email}
                </span>
              </div>
              <button
                onClick={toggleTheme}
                className="p-2 text-gray-500 dark:text-gray-400 hover:text-gray-700 dark:hover:text-gray-200 hover:bg-gray-100 dark:hover:bg-gray-700 rounded-lg transition-colors"
                title={theme === 'dark' ? 'Modo claro' : 'Modo oscuro'}
              >
                {theme === 'dark' ? <Sun className="w-5 h-5" /> : <Moon className="w-5 h-5" />}
              </button>
              <button
                onClick={logout}
                className="p-2 text-gray-500 dark:text-gray-400 hover:text-gray-700 dark:hover:text-gray-200 hover:bg-gray-100 dark:hover:bg-gray-700 rounded-lg transition-colors"
                title="Cerrar sesión"
              >
                <LogOut className="w-5 h-5" />
              </button>
            </div>
          </div>
        </div>
      </header>

      {sync && (
        <div className="bg-white dark:bg-gray-800 border-b border-primary-200 dark:border-gray-700" role="status" aria-live="polite">
          <div className="max-w-7xl mx-auto px-4 sm:px-6 lg:px-8 py-1.5 flex items-center gap-2 text-xs text-gray-600 dark:text-gray-300">
            <Loader2 className="w-3.5 h-3.5 animate-spin flex-shrink-0 text-primary-600 dark:text-primary-400" />
            <span className="flex-shrink-0">{syncLabel}</span>
            <div
              className="flex-1 h-1.5 bg-gray-200 dark:bg-gray-700 rounded-full overflow-hidden"
              role="progressbar"
              aria-valuemin={0}
              aria-valuemax={100}
              aria-valuenow={syncPercent ?? undefined}
            >
              <div
                className={syncPercent == null
                  ? 'h-full w-1/3 bg-primary-600 rounded-full motion-safe:animate-pulse'
                  : 'h-full bg-primary-600 rounded-full transition-all duration-500'}
                style={syncPercent == null ? undefined : { width: `${syncPercent}%` }}
              />
            </div>
            {syncPercent != null && <span className="tabular-nums flex-shrink-0">{syncPercent}%</span>}
            {syncEta && <span className="flex-shrink-0 hidden sm:inline">Faltan {syncEta}</span>}
          </div>
        </div>
      )}

      <div className="flex flex-1">
        <aside className="w-52 sm:w-56 flex-shrink-0 bg-white dark:bg-gray-800 border-r border-primary-200 dark:border-gray-700 transition-colors">
          <nav className="p-3 space-y-1 sticky top-16">
            <button
              type="button"
              onClick={() => setComposing(true)}
              className="btn-primary w-full flex items-center justify-center gap-2 text-sm mb-2"
            >
              <Pencil className="w-4 h-4" />
              Redactar
            </button>
            {NAV_ITEMS.filter((item) => !item.adminOnly || user?.role === 'ADMIN').map(({ to, label, icon: Icon, end, counterKey }) => (
              <NavLink
                key={to}
                to={to}
                end={end}
                className={({ isActive }) => clsx(
                  'flex items-center gap-3 px-3 py-2 rounded-lg text-sm font-medium transition-colors',
                  isActive
                    ? 'bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-300'
                    : 'text-gray-600 dark:text-gray-300 hover:bg-gray-100 dark:hover:bg-gray-700 hover:text-gray-900 dark:hover:text-gray-100'
                )}
              >
                <Icon className="w-4 h-4 flex-shrink-0" />
                <span className="truncate flex-1">{label}</span>
                {counterKey && counts[counterKey] > 0 && (
                  <span className="text-xs font-semibold text-primary-700 dark:text-primary-300" aria-label={`${counts[counterKey]} no leídos`}>
                    {counts[counterKey]}
                  </span>
                )}
              </NavLink>
            ))}
          </nav>
        </aside>

        <main className="flex-1 min-w-0">
          <Outlet />
        </main>

        {composing && (
          <div role="dialog" aria-label="Nuevo mail" className="fixed inset-0 z-50 flex items-center justify-center bg-black/40 p-4">
            <div className="card w-full max-w-lg max-h-[90vh] flex flex-col p-4 dark:bg-gray-800">
              <div className="flex justify-end">
                <button type="button" onClick={() => setComposing(false)} className="text-sm text-gray-500 hover:text-gray-800 dark:text-gray-400">
                  Cerrar
                </button>
              </div>
              <ComposeForm onBack={() => setComposing(false)} />
            </div>
          </div>
        )}
      </div>
      </div>

      <AssistantPanel />
    </ScreenScopeProvider>
  );
}