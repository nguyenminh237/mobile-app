import {useCallback, useEffect, useState} from 'react';
import type {ReactNode} from 'react';
import {ApiFailure, errorMessage} from '../api/client';
import type {Status} from '../api/types';
import {useAuth} from '../auth';

export function useResource<T>(path: string) {
  const {api} = useAuth();
  const [revision, setRevision] = useState(0);
  const [state, setState] = useState<{loading: boolean; data?: T; error?: unknown}>({loading: true});
  const reload = useCallback(() => setRevision(value => value + 1), []);
  useEffect(() => {
    const controller = new AbortController(); let alive = true;
    setState({loading: true});
    api.request<T>(path, {signal: controller.signal}).then(data => {if (alive) setState({loading: false, data});})
      .catch(error => {if (alive && !(error instanceof ApiFailure && error.kind === 'cancelled')) setState({loading: false, error});});
    return () => {alive = false; controller.abort();};
  }, [api, path, revision]);
  return {...state, reload};
}

export function Icon({name, size = 20}: {name: 'grid' | 'users' | 'history' | 'shield' | 'arrow' | 'lock' | 'check' | 'logout' | 'refresh' | 'search'; size?: number}) {
  const paths: Record<typeof name, ReactNode> = {
    grid: <><rect x="3" y="3" width="7" height="7" rx="1.5"/><rect x="14" y="3" width="7" height="7" rx="1.5"/><rect x="3" y="14" width="7" height="7" rx="1.5"/><rect x="14" y="14" width="7" height="7" rx="1.5"/></>,
    users: <><path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2m20 0v-2a4 4 0 0 0-3-3.87M16 3.13a4 4 0 0 1 0 7.75"/><circle cx="9" cy="7" r="4"/></>,
    history: <><path d="M3 11a9 9 0 1 1 2.7 7M3 3v8h8m1-5v6l4 2"/></>,
    shield: <><path d="m12 3 8 3v6c0 5-8 9-8 9s-8-4-8-9V6l8-3Z"/><path d="m8 12 3 3 5-6"/></>,
    arrow: <path d="m9 5 7 7-7 7"/>,
    lock: <><rect x="4" y="11" width="16" height="10" rx="2"/><path d="M8 11V7a4 4 0 0 1 8 0v4m-4 4v2"/></>,
    check: <path d="m5 12 4 4L19 6"/>,
    logout: <><path d="M9 3H4v18h5m6-14 5 5-5 5m5-5H9"/></>,
    refresh: <><path d="M20 7A9 9 0 1 0 21 14m-1-12v6h-6"/></>,
    search: <><circle cx="10.5" cy="10.5" r="6.5"/><path d="m16 16 5 5"/></>,
  };
  return <svg width={size} height={size} viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true">{paths[name]}</svg>;
}
export function StatusBadge({status}: {status: Status}) {
  return <span className={`badge ${status === 'ACTIVE' ? 'badge-active' : 'badge-locked'}`}><span/>{status === 'ACTIVE' ? 'Hoạt động' : 'Đã khóa'}</span>;
}
export function Loading({label = 'Đang tải dữ liệu…'}: {label?: string}) {
  return <div className="loading" role="status"><span className="spinner"/>{label}</div>;
}
export function ErrorPanel({error, retry}: {error: unknown; retry?: () => void}) {
  return <div className="error-panel" role="alert"><strong>Chưa tải được dữ liệu</strong><p>{errorMessage(error)}</p>
    {error instanceof ApiFailure && error.traceId && <small>Mã tra cứu: <span className="mono">{error.traceId}</span></small>}
    {retry && <button className="button secondary" onClick={retry}><Icon name="refresh" size={16}/>Thử lại</button>}</div>;
}
export function Empty({title, children}: {title: string; children?: ReactNode}) {
  return <div className="empty"><span className="empty-icon"><Icon name="search" size={26}/></span><h3>{title}</h3><p>{children || 'Dữ liệu sẽ xuất hiện tại đây khi có hoạt động mới.'}</p></div>;
}
export function PageHeading({eyebrow, title, description, children}: {eyebrow: string; title: string; description: string; children?: ReactNode}) {
  return <header className="page-heading"><div><div className="eyebrow">{eyebrow}</div><h1>{title}</h1><p>{description}</p></div>{children}</header>;
}
export function Pagination({page, size, total, pages, loading, onPage, onSize}: {page: number; size: number; total: string; pages: number; loading: boolean; onPage: (page: number) => void; onSize: (size: number) => void}) {
  return <div className="pagination"><span>{number(total)} kết quả</span><div className="pagination-controls"><label>Số dòng <select aria-label="Số dòng mỗi trang" value={size} disabled={loading} onChange={e => onSize(Number(e.target.value))}>{[10,20,50,100].map(value => <option key={value}>{value}</option>)}</select></label>
    <button className="button small secondary" disabled={loading || page === 0} onClick={() => onPage(page - 1)}>Trước</button>
    <span>Trang {page + 1} / {Math.max(1, pages)}</span><button className="button small secondary" disabled={loading || page + 1 >= pages} onClick={() => onPage(page + 1)}>Sau</button></div></div>;
}
export function number(value: string) {try {return BigInt(value).toLocaleString('vi-VN');} catch {return '—';}}
export function date(value: string) {const d = new Date(value); return Number.isNaN(d.getTime()) ? '—' : new Intl.DateTimeFormat('vi-VN', {dateStyle: 'short', timeStyle: 'short'}).format(d);}
export function initials(name: string) {return name.trim().split(/\s+/).slice(-2).map(part => [...part][0] || '').join('').toLocaleUpperCase('vi');}
export function actionName(action: string) {return ({ADMIN_GRANTED: 'Cấp quyền quản trị', USER_LOCKED: 'Khóa tài khoản', USER_UNLOCKED: 'Mở khóa tài khoản'} as Record<string, string>)[action] || action;}
