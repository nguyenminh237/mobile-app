import type {AuditPage, Dashboard as DashboardData} from '../api/types';
import {actionName, date, Empty, ErrorPanel, Icon, Loading, number, PageHeading, useResource} from '../components/common';

export function Dashboard() {
  const stats = useResource<DashboardData>('/api/v1/admin/dashboard');
  const recent = useResource<AuditPage>('/api/v1/admin/audit-logs?size=5');
  const cards = stats.data ? [
    {title: 'Tổng người dùng', value: stats.data.totalUsers, label: 'Tài khoản người dùng', icon: 'users' as const, color: 'teal'},
    {title: 'Đang hoạt động', value: stats.data.activeUsers, label: 'Được phép truy cập', icon: 'check' as const, color: 'green'},
    {title: 'Đã khóa', value: stats.data.lockedUsers, label: 'Đã hạn chế truy cập', icon: 'lock' as const, color: 'amber'},
    {title: 'Người dùng mới', value: stats.data.newUsersLast7Days, label: 'Trong 7 ngày gần nhất', icon: 'users' as const, color: 'blue'},
  ] : [];
  const total = BigInt(stats.data?.totalUsers || '0');
  const active = BigInt(stats.data?.activeUsers || '0');
  const activePercent = total > 0n ? Number(active * 1000n / total) / 10 : 0;
  return <><PageHeading eyebrow="KHÔNG GIAN QUẢN TRỊ" title="Tổng quan" description="Nắm bắt tình trạng tài khoản và các thao tác quản trị gần đây."><button className="button secondary" disabled={stats.loading || recent.loading} onClick={() => {stats.reload(); recent.reload();}}><Icon name="refresh" size={16}/>Làm mới</button></PageHeading>
    {stats.loading ? <Loading/> : stats.error ? <ErrorPanel error={stats.error} retry={stats.reload}/> : <>
      <div className="stat-grid">{cards.map(card => <section className="stat-card" key={card.title}><div className="stat-top"><span>{card.title}</span><span className={`stat-icon ${card.color}`}><Icon name={card.icon}/></span></div><strong>{number(card.value)}</strong><small>{card.label}</small></section>)}</div>
      <div className="dashboard-row"><section className="panel account-health"><div className="panel-heading"><div><h2>Trạng thái tài khoản</h2><p>Phân bố người dùng hiện tại</p></div><Icon name="shield"/></div>
        {total === 0n ? <Empty title="Chưa có người dùng"/> : <><div className="health-number">{activePercent.toLocaleString('vi-VN')}<span>% hoạt động</span></div><div className="health-bar" aria-label={`${activePercent}% tài khoản hoạt động`}><span style={{width: `${activePercent}%`}}/></div><div className="health-legend"><span><i className="dot green"/>Hoạt động <b>{number(stats.data!.activeUsers)}</b></span><span><i className="dot amber"/>Đã khóa <b>{number(stats.data!.lockedUsers)}</b></span></div></>}
        <p className="panel-note">Thống kê không bao gồm tài khoản quản trị.</p></section>
        <section className="panel quick-panel"><span className="eyebrow">THAO TÁC THƯỜNG DÙNG</span><h2>Quản lý rõ ràng,<br/>theo dõi đầy đủ.</h2><p>Xem chi tiết tài khoản trước khi thực hiện thay đổi trạng thái.</p><a className="button primary" href="#/users">Đến danh sách người dùng<Icon name="arrow" size={16}/></a><a className="text-link" href="#/audit">Tra cứu nhật ký quản trị →</a></section></div>
      <p className="as-of">Cập nhật lúc {date(stats.data!.asOf)} · Thời gian hiển thị theo thiết bị</p></>}
    <section className="panel"><div className="panel-heading"><div><h2>Hoạt động quản trị gần đây</h2><p>5 thao tác mới nhất trong hệ thống</p></div><a className="text-link" href="#/audit">Xem tất cả →</a></div>
      {recent.loading ? <Loading/> : recent.error ? <ErrorPanel error={recent.error} retry={recent.reload}/> : !recent.data?.items.length ? <Empty title="Chưa có hoạt động quản trị"/> : <div className="table-scroll"><table><thead><tr><th>Thao tác</th><th>Người thực hiện</th><th>Người dùng</th><th>Thời gian</th></tr></thead><tbody>{recent.data.items.map(item => <tr key={item.id}><td><span className={`action-label ${item.action === 'USER_LOCKED' ? 'locked' : ''}`}>{actionName(item.action)}</span></td><td className="mono">#{item.actorId}</td><td className="mono">{item.targetUserId ? `#${item.targetUserId}` : '—'}</td><td>{date(item.createdAt)}</td></tr>)}</tbody></table></div>}
    </section></>;
}
