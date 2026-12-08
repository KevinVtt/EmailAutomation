import { describe, it, expect, vi, beforeAll, beforeEach } from 'vitest';
import { render, screen, act, waitFor } from '@testing-library/react';
import { MemoryRouter, Routes, Route } from 'react-router-dom';
import { AuthContext } from '../context/AuthContext';
import { ThemeProvider } from '../context/ThemeContext';

vi.mock('../hooks/useWebSocket', () => ({ useWebSocket: vi.fn() }));

import { useWebSocket } from '../hooks/useWebSocket';
import Layout from '../components/Layout';

beforeAll(() => {
  Object.defineProperty(window, 'matchMedia', {
    writable: true,
    value: vi.fn().mockImplementation((query) => ({
      matches: false,
      media: query,
      onchange: null,
      addListener: vi.fn(),
      removeListener: vi.fn(),
      addEventListener: vi.fn(),
      removeEventListener: vi.fn(),
      dispatchEvent: vi.fn(),
    })),
  });
});

const mockAuth = {
  user: { id: 'u1', email: 'test@example.com', name: 'Test', provider: 'google' },
  loading: false,
  login: vi.fn(),
  logout: vi.fn(),
};

function renderLayout() {
  render(
    <AuthContext.Provider value={mockAuth}>
      <ThemeProvider>
        <MemoryRouter initialEntries={['/inbox']}>
          <Routes>
            <Route element={<Layout />}>
              <Route path="inbox" element={<div>Inbox view</div>} />
            </Route>
          </Routes>
        </MemoryRouter>
      </ThemeProvider>
    </AuthContext.Provider>
  );
  return useWebSocket.mock.calls[0][1];
}

describe('Layout global sync bar', () => {
  beforeEach(() => {
    sessionStorage.clear();
    useWebSocket.mockClear();
  });

  it('shows progress and hides the bar when the sync completes', async () => {
    const handlers = renderLayout();

    act(() => {
      handlers.onNotifications({ type: 'notification', message: 'sync_started:incremental' });
    });
    expect(await screen.findByText('Buscando correos nuevos…')).toBeTruthy();
    expect(screen.getByRole('progressbar')).toBeTruthy();

    act(() => {
      handlers.onNotifications({ type: 'notification', message: 'sync_progress:40:100' });
    });
    expect(screen.getByText('40%')).toBeTruthy();

    act(() => {
      handlers.onNotifications({ type: 'notification', message: 'sync_complete' });
    });
    await waitFor(() => expect(screen.queryByRole('progressbar')).toBeNull(), { timeout: 3000 });
  });

  it('estimates the remaining time from the previous sync duration', async () => {
    sessionStorage.setItem('syncDurationMs:incremental', '5000');
    const handlers = renderLayout();

    act(() => {
      handlers.onNotifications({ type: 'notification', message: 'sync_started:incremental' });
    });

    expect(await screen.findByText('Faltan ~5 s')).toBeTruthy();
  });
});
