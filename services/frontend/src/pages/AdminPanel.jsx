import { useCallback, useEffect, useState } from 'react';
import { useAuth } from '../hooks/useAuth';
import { api } from '../lib/api';
import { Check, X, Power, ShieldCheck } from 'lucide-react';

const TABS = [
  { key: 'pending', label: 'Solicitudes' },
  { key: 'active', label: 'Usuarios' },
  { key: 'inactive', label: 'Desactivados y rechazados' },
];

function classify(user) {
  if (user.status === 'PENDING') return 'pending';
  if (user.status === 'REJECTED') return 'inactive';
  return user.active ? 'active' : 'inactive';
}

export default function AdminPanel() {
  const { user } = useAuth();
  const [users, setUsers] = useState([]);
  const [tab, setTab] = useState('pending');
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState(null);
  const [busyId, setBusyId] = useState(null);

  const load = useCallback(async () => {
    setLoading(true);
    try {
      setUsers(await api.admin.list());
      setError(null);
    } catch (e) {
      setError(e.message);
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => { load(); }, [load]);

  const run = async (id, action) => {
    setBusyId(id);
    try {
      await action(id);
      await load();
    } catch (e) {
      setError(e.message);
    } finally {
      setBusyId(null);
    }
  };

  const visible = users.filter((u) => classify(u) === tab);

  return (
    <div className="max-w-5xl mx-auto p-4 sm:p-6">
      <div className="flex items-center gap-2 mb-4">
        <ShieldCheck className="w-5 h-5 text-primary-600" />
        <h1 className="text-xl font-bold text-gray-900 dark:text-gray-100">Administración</h1>
      </div>

      <div className="flex gap-1 mb-4 border-b border-gray-200 dark:border-gray-700">
        {TABS.map(({ key, label }) => (
          <button
            key={key}
            type="button"
            onClick={() => setTab(key)}
            className={`px-3 py-2 text-sm font-medium border-b-2 -mb-px ${
              tab === key
                ? 'border-primary-600 text-primary-700 dark:text-primary-300'
                : 'border-transparent text-gray-500 dark:text-gray-400 hover:text-gray-800 dark:hover:text-gray-200'
            }`}
          >
            {label}
          </button>
        ))}
      </div>

      {error && <p className="mb-3 text-sm text-red-600 dark:text-red-400">{error}</p>}
      {tab === 'pending' && (
        <p className="mb-3 text-xs text-amber-700 dark:text-amber-400">
          En modo desarrollo, después de aprobar agregá el email como test user en Google Cloud
          para que pueda iniciar sesión.
        </p>
      )}

      <div className="card divide-y divide-gray-200 dark:divide-gray-700">
        {loading && <p className="p-4 text-sm text-gray-500">Cargando…</p>}
        {!loading && visible.length === 0 && (
          <p className="p-4 text-sm text-gray-500">No hay usuarios en esta pestaña.</p>
        )}
        {!loading && visible.map((u) => (
          <div key={u.id} className="p-4 flex flex-wrap items-center gap-3">
            <div className="min-w-0 flex-1">
              <p className="text-sm font-medium text-gray-900 dark:text-gray-100 truncate">
                {u.name || u.email}
              </p>
              <p className="text-xs text-gray-500 dark:text-gray-400 truncate">{u.email}</p>
              {u.requestMessage && (
                <p className="text-xs text-gray-600 dark:text-gray-300 mt-1 whitespace-pre-wrap">
                  {u.requestMessage}
                </p>
              )}
            </div>

            {u.isSuperAdmin ? (
              <span className="text-xs font-semibold px-2 py-1 rounded bg-primary-50 dark:bg-primary-900/30 text-primary-700 dark:text-primary-300">
                Super admin
              </span>
            ) : user?.isSuperAdmin ? (
              <select
                className="input text-sm py-1"
                aria-label={`Rol de ${u.email}`}
                value={u.role || 'USER'}
                disabled={busyId === u.id}
                onChange={(e) => run(u.id, (id) => api.admin.setRole(id, e.target.value))}
              >
                <option value="USER">Usuario</option>
                <option value="ADMIN">Admin</option>
              </select>
            ) : (
              <span className="text-xs text-gray-500 dark:text-gray-400">
                {u.role === 'ADMIN' ? 'Admin' : 'Usuario'}
              </span>
            )}

            {u.isSuperAdmin ? null : tab === 'pending' ? (
              <>
                <button
                  type="button"
                  disabled={busyId === u.id}
                  onClick={() => run(u.id, api.admin.approve)}
                  className="btn-primary text-sm flex items-center gap-1"
                >
                  <Check className="w-4 h-4" /> Aprobar
                </button>
                <button
                  type="button"
                  disabled={busyId === u.id}
                  onClick={() => window.confirm(`¿Rechazar a ${u.email}?`)
                    && run(u.id, api.admin.reject)}
                  className="text-sm text-red-600 dark:text-red-400 flex items-center gap-1"
                >
                  <X className="w-4 h-4" /> Rechazar
                </button>
              </>
            ) : tab === 'active' ? (
              <button
                type="button"
                disabled={busyId === u.id}
                onClick={() => window.confirm(`¿Desactivar a ${u.email}?`)
                  && run(u.id, api.admin.deactivate)}
                className="text-sm text-red-600 dark:text-red-400 flex items-center gap-1"
              >
                <Power className="w-4 h-4" /> Desactivar
              </button>
            ) : (
              <button
                type="button"
                disabled={busyId === u.id}
                onClick={() => run(u.id, u.status === 'REJECTED' ? api.admin.approve : api.admin.activate)}
                className="btn-primary text-sm flex items-center gap-1"
              >
                <Power className="w-4 h-4" /> Activar
              </button>
            )}
          </div>
        ))}
      </div>
    </div>
  );
}
