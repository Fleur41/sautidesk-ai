import { Compass } from 'lucide-react'
import { lazy, useSyncExternalStore } from 'react'
import { Link, Route, Routes, useLocation } from 'react-router'
import { Layout } from './components/Layout'
import { EmptyState } from './components/ui'
import { AuthPage } from './features/auth/AuthPage'
import { ResetPasswordPage } from './features/auth/ResetPasswordPage'
import { session } from './lib/api'

const DashboardPage = lazy(() => import('./features/dashboard/DashboardPage'))
const LiveCallsPage = lazy(() => import('./features/calls/LiveCallsPage'))
const CallHistoryPage = lazy(() => import('./features/calls/CallHistoryPage'))
const CallPage = lazy(() => import('./features/calls/CallPage'))
const AppointmentsPage = lazy(() => import('./features/appointments/AppointmentsPage'))
const CustomersPage = lazy(() => import('./features/customers/CustomersPage'))
const CustomerPage = lazy(() => import('./features/customers/CustomerPage'))
const AnalyticsPage = lazy(() => import('./features/analytics/AnalyticsPage'))
const SettingsPage = lazy(() => import('./features/settings/SettingsPage'))
const SearchPage = lazy(() => import('./features/search/SearchPage'))
const NotificationsPage = lazy(() => import('./features/notifications/NotificationsPage'))

export function App() {
  const signedIn = useSyncExternalStore(session.subscribe, session.signedIn)
  const { pathname } = useLocation()
  if (pathname === '/reset-password') return <ResetPasswordPage /> // Also for someone who is signed in.
  if (!signedIn) return <AuthPage /> // The address stays, so signing in opens the page they wanted.
  return (
    <Routes>
      <Route element={<Layout />}>
        <Route index element={<DashboardPage />} />
        <Route path="live" element={<LiveCallsPage />} />
        <Route path="calls" element={<CallHistoryPage />} />
        <Route path="calls/:id" element={<CallPage />} />
        <Route path="appointments" element={<AppointmentsPage />} />
        <Route path="customers" element={<CustomersPage />} />
        <Route path="customers/:id" element={<CustomerPage />} />
        <Route path="analytics" element={<AnalyticsPage />} />
        <Route path="settings" element={<SettingsPage />} />
        <Route path="search" element={<SearchPage />} />
        <Route path="notifications" element={<NotificationsPage />} />
        <Route
          path="*"
          element={
            <EmptyState icon={Compass} title="This page does not exist">
              <Link to="/" className="font-semibold text-brand underline">
                Go to the dashboard
              </Link>
            </EmptyState>
          }
        />
      </Route>
    </Routes>
  )
}
