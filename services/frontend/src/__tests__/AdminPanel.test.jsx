import { describe, it, expect, vi, beforeEach } from 'vitest';
import { render, screen, fireEvent, waitFor } from '@testing-library/react';
import { AuthContext } from '../context/AuthContext';

vi.mock('../lib/api', () => ({
  api: {
    admin: {
      list: vi.fn(),
      approve: vi.fn(),
      reject: vi.fn(),
      activate: vi.fn(),
      deactivate: vi.fn(),
      setRole: vi.fn(),
    },
  },
}));

import { api } from '../lib/api';
import AdminPanel from '../pages/AdminPanel';

const USERS = [
  { id: 'p1', email: 'pend@example.com', name: 'Pendiente', role: 'USER', active: false, status: 'PENDING', isSuperAdmin: false, requestMessage: 'Necesito acceso' },
  { id: 's1', email: 'jefe@example.com', name: 'Jefe', role: 'ADMIN', active: true, status: 'APPROVED', isSuperAdmin: true },
];

function renderPanel() {
  return render(
    <AuthContext.Provider value={{ user: { id: 's1', role: 'ADMIN', isSuperAdmin: true }, loading: false }}>
      <AdminPanel />
    </AuthContext.Provider>
  );
}

describe('AdminPanel', () => {
  beforeEach(() => {
    vi.clearAllMocks();
    api.admin.list.mockResolvedValue(USERS);
    api.admin.approve.mockResolvedValue({});
  });

  it('shows pending requests and approves them', async () => {
    renderPanel();
    await screen.findByText('Pendiente');
    expect(screen.getByText('Necesito acceso')).toBeTruthy();

    fireEvent.click(screen.getByText('Aprobar'));

    await waitFor(() => expect(api.admin.approve).toHaveBeenCalledWith('p1'));
  });

  it('leaves the superadmin row without role select or actions', async () => {
    renderPanel();
    await screen.findByText('Pendiente');

    fireEvent.click(screen.getByText('Usuarios'));

    expect(await screen.findByText('Jefe')).toBeTruthy();
    expect(screen.getByText('Super admin')).toBeTruthy();
    expect(screen.queryByLabelText('Rol de jefe@example.com')).toBeNull();
    expect(screen.queryByText('Desactivar')).toBeNull();
  });
});
