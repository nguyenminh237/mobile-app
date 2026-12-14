import {useEffect, useRef, useState} from 'react';
import type {FormEvent} from 'react';
import type {AdminUser, Status} from '../api/types';
import {ApiFailure, errorMessage} from '../api/client';
import {useAuth} from '../auth';
import {date, ErrorPanel, Icon, initials, Loading, PageHeading, StatusBadge, useResource} from '../components/common';

export function UserDetail({id}: {id: string}) {
  const resource = useResource<AdminUser>(`/api/v1/admin/users/${id}`);
  const {user: actor} = useAuth(); const [dialog, setDialog] = useState(false); const [notice, setNotice] = useState('');
  const user = resource.data;
  return <><a className="back-link" href="#/users">← Danh sách người dùng</a><PageHeading eyebrow="QUẢN LÝ TÀI KHOẢN" title="Chi tiết tài khoản" description="Thông tin tài khoản và quyền truy cập hiện tại."><button className="button secondary" onClick={resource.reload} disabled={resource.loading}><Icon name="refresh" size={16}/>Làm mới</button></PageHeading>
    {notice && <div className="success-notice" role="status">{notice}</div>}
    {resource.loading ? <Loading/> : resource.error ? <ErrorPanel error={resource.error} retry={resource.reload}/> : user && <div className="detail-grid"><section className="panel"><div className="profile-heading"><span className="avatar large">{initials(user.displayName)}</span><div><h2>{user.displayName}</h2><p>{user.email}</p><StatusBadge status={user.status}/></div></div><dl className="details"><div><dt>ID tài khoản</dt><dd className="mono">{user.id}</dd></div><div><dt>Vai trò</dt><dd>{user.role === 'ADMIN' ? 'Quản trị viên' : 'Người dùng'}</dd></div><div><dt>Ngày tạo</dt><dd>{date(user.createdAt)}</dd></div><div><dt>Cập nhật gần nhất</dt><dd>{date(user.updatedAt)}</dd></div><div><dt>Phiên bản dữ liệu</dt><dd className="mono">{user.version}</dd></div></dl></section>
      <section className="panel access-panel"><span className="access-icon"><Icon name="shield" size={25}/></span><h2>Quyền truy cập</h2><p>{user.status === 'ACTIVE' ? 'Tài khoản hiện được phép đăng nhập và sử dụng ứng dụng.' : 'Tài khoản đang bị khóa và không thể đăng nhập.'}</p>
        {user.role === 'ADMIN' || user.id === actor?.id ? <div className="notice">Không thể thay đổi trạng thái tài khoản quản trị tại đây.</div> : <><div className="access-explanation"><strong>{user.status === 'ACTIVE' ? 'Khi khóa tài khoản' : 'Khi mở khóa tài khoản'}</strong><p>{user.status === 'ACTIVE' ? 'Mọi phiên đăng nhập hiện có sẽ bị thu hồi. Người dùng sẽ không thể truy cập cho đến khi được mở khóa.' : 'Người dùng có thể đăng nhập lại. Các phiên và token cũ sẽ không được khôi phục.'}</p></div><button className={`button ${user.status === 'ACTIVE' ? 'danger' : 'primary'}`} onClick={() => setDialog(true)}><Icon name={user.status === 'ACTIVE' ? 'lock' : 'check'} size={17}/>{user.status === 'ACTIVE' ? 'Khóa tài khoản' : 'Mở khóa tài khoản'}</button></>}
        <a className="text-link" href={`#/audit?targetUserId=${user.id}`}>Xem nhật ký tài khoản →</a></section></div>}
    {dialog && user && <StatusDialog initial={user} onClose={() => {setDialog(false); resource.reload();}} onComplete={updated => {setDialog(false); setNotice(updated.status === 'LOCKED' ? 'Đã khóa tài khoản và thu hồi các phiên đăng nhập.' : 'Đã mở khóa tài khoản. Người dùng cần đăng nhập lại.'); resource.reload();}}/>}</>;
}

function StatusDialog({initial, onClose, onComplete}: {initial: AdminUser; onClose: () => void; onComplete: (updated: AdminUser) => void}) {
  const {api} = useAuth(); const dialog = useRef<HTMLDialogElement>(null); const alive = useRef(true); const inFlight = useRef(false);
  const [current, setCurrent] = useState(initial); const [reason, setReason] = useState(''); const [busy, setBusy] = useState(false);
  const [error, setError] = useState<unknown>(); const [mustReload, setMustReload] = useState(false); const [reloaded, setReloaded] = useState(false);
  const desired: Status = initial.status === 'ACTIVE' ? 'LOCKED' : 'ACTIVE'; const lock = desired === 'LOCKED';
  const length = [...reason.trim()].length;
  useEffect(() => {alive.current = true; dialog.current?.showModal(); return () => {alive.current = false; dialog.current?.close();};}, []);
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (inFlight.current || mustReload || length < 1 || length > 500 || current.status === desired || current.role !== 'USER') return;
    inFlight.current = true; setBusy(true); setError(undefined);
    try {
      const result = await api.request<AdminUser>(`/api/v1/admin/users/${current.id}/${lock ? 'lock' : 'unlock'}`,
        {method: 'POST', body: {version: current.version, reason: reason.trim()}});
      if (alive.current) onComplete(result);
    } catch (cause) {
      if (alive.current) {
        setError(cause);
        // Any uncertain write or stale snapshot requires a fresh GET and explicit confirmation.
        if (!(cause instanceof ApiFailure && cause.status === 400)) setMustReload(true);
      }
    } finally {inFlight.current = false; if (alive.current) setBusy(false);}
  }
  async function reload() {
    if (inFlight.current) return; inFlight.current = true; setBusy(true);
    try {const latest = await api.request<AdminUser>(`/api/v1/admin/users/${current.id}`); if (alive.current) {setCurrent(latest); setMustReload(false); setError(undefined); setReloaded(true);}}
    catch (cause) {if (alive.current) setError(cause);}
    finally {inFlight.current = false; if (alive.current) setBusy(false);}
  }
  return <dialog ref={dialog} className="status-dialog" aria-labelledby="status-title" onCancel={event => {if (busy) event.preventDefault(); else onClose();}}><form onSubmit={submit}><span className={`dialog-symbol ${lock ? 'amber' : 'green'}`}><Icon name={lock ? 'lock' : 'check'} size={24}/></span><h2 id="status-title">{lock ? 'Khóa tài khoản này?' : 'Mở khóa tài khoản này?'}</h2><p><strong>{current.displayName}</strong><br/><span className="muted">{current.email}</span></p><p className="muted">{lock ? 'Các phiên đăng nhập sẽ bị thu hồi ngay sau khi thao tác thành công.' : 'Người dùng cần đăng nhập lại sau khi được mở khóa.'}</p>
    {error !== undefined && <div className="inline-error" role="alert">{errorMessage(error)}{mustReload && <p>Chưa xác nhận được trạng thái mới. Tải lại thông tin trước khi thử tiếp.</p>}{error instanceof ApiFailure && error.traceId && <small>Mã tra cứu: {error.traceId}</small>}</div>}
    {reloaded && <div className="notice" role="status">Thông tin đã được tải lại. Trạng thái hiện tại: {current.status === 'ACTIVE' ? 'Hoạt động' : 'Đã khóa'}. Hãy kiểm tra trước khi xác nhận lại.</div>}
    <label htmlFor="status-reason">Lý do {lock ? 'khóa' : 'mở khóa'} <span className="required">*</span></label><textarea id="status-reason" rows={3} value={reason} onChange={e => setReason(e.target.value)} maxLength={1000} required autoFocus disabled={busy} placeholder="Nêu lý do để lưu vào nhật ký quản trị"/>
    <div className="field-helper"><span>Không nhập mật khẩu hoặc thông tin nhạy cảm.</span><span className={length > 500 ? 'text-danger' : ''}>{length}/500</span></div>
    <div className="dialog-actions"><button className="button secondary" type="button" onClick={onClose} disabled={busy}>Hủy</button>{mustReload ? <button className="button primary" type="button" onClick={reload} disabled={busy}>Tải lại tài khoản</button> : <button className={`button ${lock ? 'danger' : 'primary'}`} disabled={busy || length < 1 || length > 500 || current.status === desired || current.role !== 'USER'}>{busy ? 'Đang xử lý…' : lock ? 'Xác nhận khóa' : 'Xác nhận mở khóa'}</button>}</div>
  </form></dialog>;
}
