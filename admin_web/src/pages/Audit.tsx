import {useState} from 'react';
import type {FormEvent} from 'react';
import type {AuditPage} from '../api/types';
import {actionName, date, Empty, ErrorPanel, Icon, Loading, PageHeading, Pagination, useResource} from '../components/common';

type Filters = {actorId: string; targetUserId: string; action: string; from: string; to: string};
const empty: Filters = {actorId: '', targetUserId: '', action: '', from: '', to: ''};
function initial(): Filters {
  const target = new URLSearchParams(window.location.hash.split('?')[1] || '').get('targetUserId') || '';
  return {...empty, targetUserId: validId(target) ? target : ''};
}
function validId(value: string) {return /^[1-9][0-9]{0,18}$/.test(value) && BigInt(value) <= 9223372036854775807n;}
function utc(value: string) {
  const d = new Date(value);
  if (Number.isNaN(d.getTime()) || d.getUTCFullYear() < 1000 || d.getUTCFullYear() > 9999) throw new Error('Thời gian chưa hợp lệ.');
  return d.toISOString();
}
export function Audit() {
  const [draft, setDraft] = useState<Filters>(initial); const [filters, setFilters] = useState<Filters>(initial);
  const [page, setPage] = useState(0); const [size, setSize] = useState(20); const [validation, setValidation] = useState('');
  const params = new URLSearchParams({page: String(page), size: String(size)});
  for (const [key, value] of Object.entries(filters)) if (value) params.set(key, value);
  const resource = useResource<AuditPage>(`/api/v1/admin/audit-logs?${params}`);
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    if ((draft.actorId && !validId(draft.actorId)) || (draft.targetUserId && !validId(draft.targetUserId))) {setValidation('ID phải là số nguyên dương hợp lệ, không có số 0 ở đầu.'); return;}
    try {
      const from = draft.from ? utc(draft.from) : ''; const to = draft.to ? utc(draft.to) : '';
      if (from && to && from >= to) {setValidation('Thời gian bắt đầu phải trước thời gian kết thúc.'); return;}
      setFilters({...draft, from, to}); setPage(0); setValidation('');
    } catch {setValidation('Thời gian chưa hợp lệ hoặc nằm ngoài phạm vi hỗ trợ.');}
  }
  function reset() {setDraft(empty); setFilters(empty); setPage(0); setValidation('');}
  const field = (key: keyof Filters, value: string) => setDraft(current => ({...current, [key]: value}));
  return <><PageHeading eyebrow="THEO DÕI HOẠT ĐỘNG" title="Nhật ký quản trị" description="Tra cứu người thực hiện, lý do và thời điểm thay đổi tài khoản."><button className="button secondary" onClick={resource.reload} disabled={resource.loading}><Icon name="refresh" size={16}/>Làm mới</button></PageHeading><section className="panel"><form className="filters audit-filters" onSubmit={submit}>
    <div className="field"><label htmlFor="audit-actor">ID quản trị viên</label><input id="audit-actor" inputMode="numeric" value={draft.actorId} onChange={e => field('actorId', e.target.value)} placeholder="Tất cả"/></div>
    <div className="field"><label htmlFor="audit-user">ID người dùng</label><input id="audit-user" inputMode="numeric" value={draft.targetUserId} onChange={e => field('targetUserId', e.target.value)} placeholder="Tất cả"/></div>
    <div className="field"><label htmlFor="audit-action">Thao tác</label><select id="audit-action" value={draft.action} onChange={e => field('action', e.target.value)}><option value="">Tất cả thao tác</option><option value="ADMIN_GRANTED">Cấp quyền quản trị</option><option value="USER_LOCKED">Khóa tài khoản</option><option value="USER_UNLOCKED">Mở khóa tài khoản</option></select></div>
    <div className="field"><label htmlFor="audit-from">Từ thời điểm</label><input id="audit-from" type="datetime-local" step="1" value={draft.from} onChange={e => field('from', e.target.value)}/></div>
    <div className="field"><label htmlFor="audit-to">Đến trước thời điểm</label><input id="audit-to" type="datetime-local" step="1" value={draft.to} onChange={e => field('to', e.target.value)}/></div>
    <div className="filter-buttons"><button className="button primary" disabled={resource.loading}>Áp dụng</button><button className="button ghost" type="button" onClick={reset}>Đặt lại</button></div></form>
    <p className="filter-note">Thời gian nhập theo múi giờ thiết bị ({Intl.DateTimeFormat().resolvedOptions().timeZone}). Không bao gồm thời điểm kết thúc.</p>
    {validation && <p className="inline-error" role="alert">{validation}</p>}
    {resource.loading ? <Loading/> : resource.error ? <ErrorPanel error={resource.error} retry={resource.reload}/> : !resource.data?.items.length ? <Empty title="Chưa có nhật ký phù hợp">Thử thay đổi bộ lọc hoặc khoảng thời gian.</Empty> : <div className="table-scroll"><table className="audit-table"><thead><tr><th>Thao tác</th><th>Người thực hiện</th><th>Người dùng</th><th>Thay đổi</th><th>Lý do / Mã tra cứu</th><th>Thời gian</th></tr></thead><tbody>{resource.data.items.map(item => <tr key={item.id}><td><span className={`action-label ${item.action === 'USER_LOCKED' ? 'locked' : ''}`}>{actionName(item.action)}</span><small className="row-subtle mono">#{item.id}</small></td><td className="mono">#{item.actorId}</td><td>{item.targetUserId ? <a className="text-link mono" href={`#/users/${item.targetUserId}`}>#{item.targetUserId}</a> : '—'}</td><td className="status-transition">{item.previousStatus ? `${item.previousStatus === 'ACTIVE' ? 'Hoạt động' : 'Đã khóa'} → ${item.newStatus === 'ACTIVE' ? 'Hoạt động' : 'Đã khóa'}` : '—'}</td><td className="audit-reason">{item.reason || '—'}{item.traceId ? <details><summary>Mã tra cứu</summary><code>{item.traceId}</code></details> : <small className="row-subtle">Thao tác từ công cụ vận hành</small>}</td><td>{date(item.createdAt)}</td></tr>)}</tbody></table></div>}
    {resource.data && <Pagination page={page} size={size} total={resource.data.totalElements} pages={resource.data.totalPages} loading={resource.loading} onPage={setPage} onSize={value => {setSize(value); setPage(0);}}/>}</section></>;
}
