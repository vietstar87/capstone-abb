import { Routes } from '@angular/router';
import { homeGuard, roleGuard } from './core/auth/role.guard';
import { ForbiddenComponent } from './shell/pages.component';

export const routes: Routes = [
  { path: '', pathMatch: 'full', canActivate: [homeGuard], children: [] },
  {
    path: 'customer/loans',
    canActivate: [roleGuard('CUSTOMER')],
    children: [
      { path: '', title: 'Hồ sơ vay', loadComponent: () => import('./customer/loans/loan-list.component').then((m) => m.LoanListComponent) },
      { path: 'new', title: 'Gửi hồ sơ vay', loadComponent: () => import('./customer/loans/loan-submit.component').then((m) => m.LoanSubmitComponent) },
      { path: ':id/disbursement', title: 'Kết quả giải ngân', loadComponent: () => import('./customer/disbursement/disbursement-result.component').then((m) => m.DisbursementResultComponent) },
      { path: ':id', title: 'Chi tiết hồ sơ', loadComponent: () => import('./customer/loans/loan-detail.component').then((m) => m.LoanDetailComponent) },
    ],
  },
  {
    path: 'customer/notifications',
    canActivate: [roleGuard('CUSTOMER')],
    title: 'Thông báo',
    loadComponent: () => import('./customer/notifications/notification-list.component').then((m) => m.NotificationListComponent),
  },
  {
    path: 'staff/approval',
    canActivate: [roleGuard('OFFICER')],
    title: 'Duyệt hồ sơ',
    loadComponent: () => import('./staff/approval/approval-queue.component').then((m) => m.ApprovalQueueComponent),
  },
  {
    path: 'admin',
    canActivate: [roleGuard('ADMIN')],
    loadComponent: () => import('./staff/admin/admin-shell.component').then((m) => m.AdminShellComponent),
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'accounts' },
      { path: 'accounts', title: 'Tài khoản và quyền', loadComponent: () => import('./staff/admin/admin-accounts.component').then((m) => m.AdminAccountsComponent) },
      { path: 'loans', title: 'Tất cả hồ sơ', loadComponent: () => import('./staff/admin/admin-loans.component').then((m) => m.AdminLoansComponent) },
      { path: 'failed-events', title: 'Event lỗi', loadComponent: () => import('./staff/admin/admin-failed-events.component').then((m) => m.AdminFailedEventsComponent) },
      { path: 'logs', title: 'Nhật ký', loadComponent: () => import('./staff/admin/admin-logs.component').then((m) => m.AdminLogsComponent) },
    ],
  },
  { path: 'forbidden', title: 'Không có quyền', component: ForbiddenComponent },
  { path: '**', redirectTo: '' },
];
