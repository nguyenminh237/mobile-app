import {useEffect, useState, useSyncExternalStore} from 'react';
import {useAuth} from './auth';
import {Icon, initials} from './components/common';
import {Audit} from './pages/Audit';
import {Dashboard} from './pages/Dashboard';
import {Login} from './pages/Login';
import {UserDetail} from './pages/UserDetail';
import {Users} from './pages/Users';

const subscribeRoute = (callback: () => void) => {window.addEventListener('hashchange', callback); return () => window.removeEventListener('hashchange', callback);};
const getRoute = () => window.location.hash || '#/';
export default function App() {
  const {api, user} = useAuth(); const route = useSyncExternalStore(subscribeRoute, getRoute, getRoute);
  const [loggingOut, setLoggingOut] = useState(false);
  useEffect(() => {setLoggingOut(false);}, [user]);
  if (!user) return <Login/>;
  const path = route.split('?')[0]; const detail = /^#\/users\/([1-9][0-9]{0,18})$/.exec(path);
  const section = path.startsWith('#/users') ? 'users' : path === '#/audit' ? 'audit' : 'home';
  const nav = [{key: 'home', href: '#/', label: 'Tổng quan', icon: 'grid' as const}, {key: 'users', href: '#/users', label: 'Người dùng', icon: 'users' as const}, {key: 'audit', href: '#/audit', label: 'Nhật ký quản trị', icon: 'history' as const}];
  return <div className="app-shell"><a href="#main-content" className="skip-link" onClick={e => {e.preventDefault(); document.getElementById('main-content')?.focus();}}>Đến nội dung chính</a><aside className="sidebar"><a className="brand" href="#/"><span className="brand-mark"><Icon name="shield" size={24}/></span><span>DACN2<span className="brand-caption">QUẢN TRỊ HỆ THỐNG</span></span></a><div className="nav-label">KHÔNG GIAN LÀM VIỆC</div><nav aria-label="Điều hướng chính">{nav.map(item => <a key={item.key} href={item.href} className={section === item.key ? 'active' : ''} aria-current={section === item.key ? 'page' : undefined}><Icon name={item.icon}/>{item.label}{section === item.key && <span className="nav-indicator"/>}</a>)}</nav><div className="sidebar-bottom"><span className="sidebar-security"><Icon name="shield" size={17}/>Quyền quản trị đang hoạt động</span><div className="sidebar-account"><span className="avatar">{initials(user.displayName)}</span><div><strong>{user.displayName}</strong><small>Quản trị viên</small></div></div><button className="logout-button" disabled={loggingOut} onClick={async () => {setLoggingOut(true); await api.logout();}}><Icon name="logout" size={18}/>{loggingOut ? 'Đang đăng xuất…' : 'Đăng xuất'}</button></div></aside>
    <div className="workspace"><header className="topbar"><div><span className="topbar-dot"/>Personal Finance<span className="topbar-divider">/</span><strong>Quản trị</strong></div><span className="admin-chip"><Icon name="shield" size={14}/>ADMIN</span></header><main id="main-content" tabIndex={-1} className="main-content">
      {path === '#/' ? <Dashboard/> : path === '#/users' ? <Users/> : path === '#/audit' ? <Audit key={route}/> : detail && BigInt(detail[1]) <= 9223372036854775807n ? <UserDetail id={detail[1]} key={detail[1]}/> : <div className="panel not-found"><h1>Trang không tồn tại</h1><p>Kiểm tra lại đường dẫn hoặc trở về trang tổng quan.</p><a className="button primary" href="#/">Về tổng quan</a></div>}
      <footer className="app-footer"><span>DACN2 · Personal Finance Admin</span><span>Quản lý tài khoản & nhật ký hệ thống</span></footer></main></div></div>;
}
