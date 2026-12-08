import { Suspense, lazy } from 'react';
import { Routes, Route, Navigate } from 'react-router-dom';
import { useAuth } from './hooks/useAuth';
import Layout from './components/Layout';

// Code-splitting: pages are lazy-loaded so each route's chunk is fetched on demand.
const Login = lazy(() => import('./pages/Login'));
const Dashboard = lazy(() => import('./pages/Dashboard'));
const Callback = lazy(() => import('./pages/Callback'));
const Inbox = lazy(() => import('./pages/Inbox'));
const Starred = lazy(() => import('./pages/Starred'));
const Spam = lazy(() => import('./pages/Spam'));
const Sent = lazy(() => import('./pages/Sent'));
const EmailDetailPage = lazy(() => import('./pages/EmailDetailPage'));
const Settings = lazy(() => import('./pages/Settings'));
const Contacts = lazy(() => import('./pages/Contacts'));
const Trash = lazy(() => import('./pages/Trash'));
const Important = lazy(() => import('./pages/Important'));
const AdminPanel = lazy(() => import('./pages/AdminPanel'));

function PageFallback() {
  return (
    <div className="flex items-center justify-center min-h-screen bg-primary-50 dark:bg-gray-900">
      <div className="animate-spin rounded-full h-8 w-8 border-b-2 border-primary-600" />
    </div>
  );
}

function ProtectedRoute({ children }) {
  const { user, loading } = useAuth();
  if (loading) {
    return <PageFallback />;
  }
  return user ? children : <Navigate to="/login" replace />;
}

function AdminRoute({ children }) {
  const { user } = useAuth();
  return user?.role === 'ADMIN' ? children : <Navigate to="/" replace />;
}

export default function App() {
  return (
    <Suspense fallback={<PageFallback />}>
      <Routes>
        <Route path="/login" element={<Login />} />
        <Route path="/auth/callback" element={<Callback />} />
        <Route
          path="/"
          element={
            <ProtectedRoute>
              <Layout />
            </ProtectedRoute>
          }
        >
          <Route index element={<Dashboard />} />
          <Route path="inbox" element={<Inbox />} />
          <Route path="starred" element={<Starred />} />
          <Route path="spam" element={<Spam />} />
          <Route path="sent" element={<Sent />} />
          <Route path="email/:id" element={<EmailDetailPage />} />
          <Route path="contacts" element={<Contacts />} />
          <Route path="trash" element={<Trash />} />
          <Route path="important" element={<Important />} />
          <Route path="admin" element={<AdminRoute><AdminPanel /></AdminRoute>} />
          <Route path="settings" element={<Settings />} />
        </Route>
        <Route path="*" element={<Navigate to="/" replace />} />
      </Routes>
    </Suspense>
  );
}
