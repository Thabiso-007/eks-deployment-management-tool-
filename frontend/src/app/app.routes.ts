import { Routes } from '@angular/router';

export const routes: Routes = [
  { path: '', pathMatch: 'full', redirectTo: 'overview' },
  {
    path: 'overview',
    loadComponent: () => import('./pages/overview/overview.page').then((m) => m.OverviewPage),
    title: 'Overview · EKS Deploy Control',
  },
  {
    path: 'services',
    loadComponent: () => import('./pages/services/services.page').then((m) => m.ServicesPage),
    title: 'Services · EKS Deploy Control',
  },
  {
    path: 'services/:serviceName',
    loadComponent: () =>
      import('./pages/service-detail/service-detail.page').then((m) => m.ServiceDetailPage),
    title: 'Service · EKS Deploy Control',
  },
  {
    path: 'networking',
    loadComponent: () => import('./pages/networking/networking.page').then((m) => m.NetworkingPage),
    title: 'Ingress & TLS · EKS Deploy Control',
  },
  {
    path: 'repositories',
    loadComponent: () =>
      import('./pages/repositories/repositories.page').then((m) => m.RepositoriesPage),
    title: 'Repositories · EKS Deploy Control',
  },
  {
    path: 'delivery',
    loadComponent: () => import('./pages/delivery/delivery.page').then((m) => m.DeliveryPage),
    title: 'Delivery · EKS Deploy Control',
  },
  {
    path: 'environments',
    loadComponent: () =>
      import('./pages/environments/environments.page').then((m) => m.EnvironmentsPage),
    title: 'Environments · EKS Deploy Control',
  },
  { path: '**', redirectTo: 'overview' },
];
