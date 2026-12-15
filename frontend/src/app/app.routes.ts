import { Routes } from '@angular/router';
import { homeGuard, roleGuard } from './core/auth/role.guard';
import { AdminPlaceholderComponent, ForbiddenComponent } from './shell/pages.component';

export const routes: Routes = [
  { path: '', pathMatch: 'full', canActivate: [homeGuard], children: [] },
  {
    path: 'customer/loans',
    canActivate: [roleGuard('CUSTOMER')],
    children: [
      { path: '', title: 'Hồ sơ vay', loadComponent: () => import('./customer/loans/loan-list.component').then((m) => m.LoanListComponent) },
      { path: 'new', title: 'Gửi hồ sơ vay', loadComponent: () => import('./customer/loans/loan-submit.component').then((m) => m.LoanSubmitComponent) },
      { path: ':id', title: 'Chi tiết hồ sơ', loadComponent: () => import('./customer/loans/loan-detail.component').then((m) => m.LoanDetailComponent) },
    ],
  },
  {
    path: 'staff/approval',
    canActivate: [roleGuard('OFFICER')],
    title: 'Duyệt hồ sơ',
    loadComponent: () => import('./staff/approval/approval-queue.component').then((m) => m.ApprovalQueueComponent),
  },
  // ADMIN area is filled in by a later task; guarded placeholder only.
  { path: 'admin', canActivate: [roleGuard('ADMIN')], title: 'Quản trị', component: AdminPlaceholderComponent },
  { path: 'forbidden', title: 'Không có quyền', component: ForbiddenComponent },
  { path: '**', redirectTo: '' },
];
