import {useState} from 'react';
import type {FormEvent} from 'react';
import type {UserPage} from '../api/types';
import {date, Empty, ErrorPanel, Icon, initials, Loading, PageHeading, Pagination, StatusBadge, useResource} from '../components/common';

export function Users() {
  const [input, setInput] = useState(''); const [statusInput, setStatusInput] = useState('');
  const [filters, setFilters] = useState({q: '', status: ''}); const [page, setPage] = useState(0); const [size, setSize] = useState(20);
  const [validation, setValidation] = useState('');
  const params = new URLSearchParams({page: String(page), size: String(size)});
  if (filters.q) params.set('q', filters.q); if (filters.status) params.set('status', filters.status);
  const resource = useResource<UserPage>(`/api/v1/admin/users?${params}`);
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); const q = input.trim();
    if ([...q].length > 100) {setValidation('Từ khóa tối đa 100 ký tự.'); return;}
    setValidation(''); setFilters({q, status: statusInput}); setPage(0);
  }
  function reset() {setInput(''); setStatusInput(''); setFilters({q: '', status: ''}); setPage(0); setValidation('');}
  return <><PageHeading eyebrow="QUẢN LÝ TÀI KHOẢN" title="Người dùng" description="Tra cứu thông tin và quản lý trạng thái truy cập của người dùng."><button className="button secondary" onClick={resource.reload} disabled={resource.loading}><Icon name="refresh" size={16}/>Làm mới</button></PageHeading>
    <section className="panel"><form className="filters users-filters" onSubmit={submit}><div className="field search-field"><label htmlFor="user-search">Tìm người dùng</label><div className="search-input"><Icon name="search" size={18}/><input id="user-search" placeholder="Tên hoặc email" value={input} onChange={e => setInput(e.target.value)} maxLength={200}/></div></div><div className="field"><label htmlFor="user-status">Trạng thái</label><select id="user-status" value={statusInput} onChange={e => setStatusInput(e.target.value)}><option value="">Tất cả trạng thái</option><option value="ACTIVE">Hoạt động</option><option value="LOCKED">Đã khóa</option></select></div><button className="button primary" disabled={resource.loading}>Tìm kiếm</button><button className="button ghost" type="button" onClick={reset}>Đặt lại</button></form>
      {validation && <p className="inline-error" role="alert">{validation}</p>}
      {resource.loading ? <Loading/> : resource.error ? <ErrorPanel error={resource.error} retry={resource.reload}/> : !resource.data?.items.length ? <Empty title="Không tìm thấy người dùng phù hợp"><span>Thử thay đổi bộ lọc hoặc <button className="link-button" onClick={reset}>xem tất cả người dùng</button>.</span></Empty> : <div className="table-scroll"><table><thead><tr><th>Người dùng</th><th>ID</th><th>Trạng thái</th><th>Ngày tạo</th><th><span className="sr-only">Thao tác</span></th></tr></thead><tbody>{resource.data.items.map(user => <tr key={user.id}><td><div className="person"><span className="avatar">{initials(user.displayName)}</span><div><strong>{user.displayName}</strong><small>{user.email}</small></div></div></td><td className="mono">#{user.id}</td><td><StatusBadge status={user.status}/></td><td>{date(user.createdAt)}</td><td><a className="table-link" href={`#/users/${user.id}`} aria-label={`Xem chi tiết ${user.displayName}`}>Chi tiết<Icon name="arrow" size={15}/></a></td></tr>)}</tbody></table></div>}
      {resource.data && <Pagination page={page} size={size} total={resource.data.totalElements} pages={resource.data.totalPages} loading={resource.loading} onPage={setPage} onSize={value => {setSize(value); setPage(0);}}/>}</section>
    <p className="page-note"><Icon name="shield" size={16}/>Danh sách chỉ gồm tài khoản người dùng. Quyền quản trị được cấp riêng bởi người vận hành.</p></>;
}
