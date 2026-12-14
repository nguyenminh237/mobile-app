import {useEffect, useRef, useState} from 'react';
import type {FormEvent} from 'react';
import {useAuth} from '../auth';
import {ApiFailure, errorMessage} from '../api/client';
import {Icon} from '../components/common';

export function Login() {
  const {api, notice} = useAuth();
  const [email, setEmail] = useState(''); const [password, setPassword] = useState('');
  const [error, setError] = useState<unknown>(); const [busy, setBusy] = useState(false); const pending = useRef(false);
  const [cooldown, setCooldown] = useState(0);
  useEffect(() => {if (!cooldown) return; const timer = setTimeout(() => setCooldown(value => Math.max(0, value - 1)), 1000); return () => clearTimeout(timer);}, [cooldown]);
  async function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault(); if (pending.current || cooldown) return;
    pending.current = true; setBusy(true); setError(undefined);
    try {await api.login(email, password);} catch (cause) {
      setError(cause); if (cause instanceof ApiFailure && cause.retryAfter) setCooldown(Math.ceil(cause.retryAfter));
    } finally {setPassword(''); pending.current = false; setBusy(false);}
  }
  return <main className="login-page"><section className="login-intro"><a className="brand" href="#/"><span className="brand-mark"><Icon name="shield" size={25}/></span><span>DACN2<span className="brand-caption">QUẢN TRỊ HỆ THỐNG</span></span></a>
    <div className="login-intro-copy"><span className="intro-pill">Không gian quản trị</span><h1>Một nơi để<br/>quản lý<br/><em>gọn gàng hơn.</em></h1><p>Theo dõi tài khoản và hoạt động quản trị của ứng dụng tài chính cá nhân.</p>
      <ul><li><Icon name="users"/>Quản lý tài khoản người dùng</li><li><Icon name="history"/>Tra cứu lịch sử thao tác</li><li><Icon name="shield"/>Kiểm soát quyền truy cập</li></ul></div><small>DACN2 · Personal Finance</small></section>
    <section className="login-form-area"><div className="login-card"><span className="login-shield"><Icon name="shield" size={27}/></span><div className="eyebrow">CHÀO MỪNG TRỞ LẠI</div><h2>Đăng nhập quản trị</h2><p className="muted">Sử dụng tài khoản đã được cấp quyền quản trị.</p>
      {notice && <div className="notice" role="status">{notice}</div>}
      {error !== undefined && <div className="inline-error" role="alert">{error instanceof ApiFailure && error.status === 403 ? 'Tài khoản này không có quyền quản trị.' : errorMessage(error)}{error instanceof ApiFailure && error.traceId && <small>Mã tra cứu: {error.traceId}</small>}</div>}
      <form onSubmit={submit}><label htmlFor="email">Email</label><input id="email" name="email" type="email" autoComplete="username" required maxLength={254} placeholder="Địa chỉ email của bạn" value={email} onChange={e => setEmail(e.target.value)} disabled={busy}/>
        <label htmlFor="password">Mật khẩu</label><input id="password" name="password" type="password" autoComplete="current-password" required value={password} onChange={e => setPassword(e.target.value)} placeholder="Nhập mật khẩu" disabled={busy}/>
        <button className="button primary login-submit" disabled={busy || cooldown > 0}>{busy ? 'Đang đăng nhập…' : cooldown ? `Thử lại sau ${cooldown}s` : 'Đăng nhập'}<Icon name="arrow" size={18}/></button></form>
      <div className="login-footnote"><Icon name="lock" size={15}/><span>Bạn cần đăng nhập lại khi tải lại trang.</span></div>
    </div><small className="login-copyright">Dành cho người quản trị được ủy quyền.</small></section></main>;
}
