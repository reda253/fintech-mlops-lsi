import { createBrowserRouter, createMemoryRouter, type RouteObject } from 'react-router-dom';
import { AppShell } from '@/components/layout/AppShell';
import { LoginPage } from '@/features/auth/LoginPage';
import { WelcomePage } from '@/features/welcome/WelcomePage';
import { DashboardPage } from '@/features/dashboard/DashboardPage';
import { UsersPage, AuditPage, MonitoringPage, GrafanaPage, ProfilePage } from '@/features/dashboard/RemainingPages';
import { ForbiddenPage, NotFoundPage } from '@/features/placeholder/StatusPages';
import { ClientsPage } from '@/features/customers/ClientsPage';
import { ClientDetailPage } from '@/features/customers/ClientDetailPage';
import { ClientFormPage } from '@/features/customers/ClientFormPage';
import { TransactionsPage } from '@/features/transactions/TransactionsPage';
import { InvestigationPage } from '@/features/investigation/InvestigationPage';
import { SmartReviewPage } from '@/features/reviews/SmartReviewPage';
import { NotificationsPage } from '@/features/notifications/NotificationsPage';
import { MlPerformancePage } from '@/features/ml/MlPerformancePage';
import { MlVisualisationsPage } from '@/features/ml/MlVisualisationsPage';
import { RequireAuth } from '../guards/RequireAuth';
import { RootRedirect } from '../guards/RootRedirect';
import { RequirePermission } from '../guards/RequirePermission';
import { PATHS } from './paths';

export const routes: RouteObject[] = [
  { path: '/', element: <RootRedirect /> },
  { path: PATHS.welcome, element: <WelcomePage /> },
  { path: PATHS.login, element: <LoginPage /> },
  {
    element: <RequireAuth />,
    children: [
      {
        element: <AppShell />,
        children: [
          { path: PATHS.dashboard, element: <DashboardPage /> },
          { path: PATHS.forbidden, element: <ForbiddenPage /> },
          { path: PATHS.profile, element: <ProfilePage /> },
          {
            element: <RequirePermission permission="customers:read" />,
            children: [
              { path: PATHS.clients, element: <ClientsPage /> },
              { path: '/clients/:id', element: <ClientDetailPage /> },
            ],
          },
          {
            element: <RequirePermission permission="customers:write" />,
            children: [
              { path: PATHS.clientNew, element: <ClientFormPage /> },
              { path: '/clients/:id/edit', element: <ClientFormPage /> },
            ],
          },
          {
            element: <RequirePermission permission="transactions:read" />,
            children: [{ path: PATHS.transactions, element: <TransactionsPage /> }],
          },
          {
            element: <RequirePermission permission="risk:read" />,
            children: [
              { path: PATHS.investigation, element: <InvestigationPage /> },
              { path: '/investigation/:transactionId', element: <InvestigationPage /> },
            ],
          },
          {
            element: <RequirePermission permission="reviews:read" />,
            children: [
              { path: PATHS.reviews, element: <SmartReviewPage /> },
              { path: '/reviews/:id', element: <SmartReviewPage /> },
            ],
          },
          {
            element: <RequirePermission permission="ml:read" />,
            children: [
              { path: PATHS.ml, element: <MlPerformancePage /> },
              { path: PATHS.mlViz, element: <MlVisualisationsPage /> },
            ],
          },
          {
            element: <RequirePermission permission="notifications:read" />,
            children: [{ path: PATHS.notifications, element: <NotificationsPage /> }],
          },
          {
            element: <RequirePermission permission="users:manage" />,
            children: [{ path: PATHS.users, element: <UsersPage /> }],
          },
          {
            element: <RequirePermission permission="audit:read" />,
            children: [{ path: PATHS.audit, element: <AuditPage /> }],
          },
          {
            element: <RequirePermission permission="monitoring:read" />,
            children: [
              { path: PATHS.monitoring, element: <MonitoringPage /> },
              { path: PATHS.grafana, element: <GrafanaPage /> },
            ],
          },
          { path: '*', element: <NotFoundPage /> },
        ],
      },
    ],
  },
];

export const createAppRouter = () => createBrowserRouter(routes);
export const createTestRouter = (initialEntries: string[]) => createMemoryRouter(routes, { initialEntries });
