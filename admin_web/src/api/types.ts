import type {components} from '../../../contracts/admin/admin-openapi.generated';

type Schemas = components['schemas'];
export type AdminUser = Schemas['AdminUser'];
export type Dashboard = Schemas['AdminDashboard'];
export type UserPage = Schemas['AdminUserPage'];
export type AuditPage = Schemas['AdminAuditPage'];
export type AuditItem = Schemas['AdminAudit'];
export type Tokens = Schemas['TokenResponse'];
export type StatusInput = Schemas['AdminStatusInput'];
export type Status = AdminUser['status'];
