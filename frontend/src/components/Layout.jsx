import { Link, NavLink, Outlet, useLocation } from 'react-router-dom';
import { useAuth } from '../app/auth';
import { isMock } from '../services/client';
const links = [
  ['/', 'Overview', '◈'], ['/stations', 'Stations', '⌖'], ['/reservations', 'Reservations', '▣'],
  ['/charging', 'Charging', 'ϟ'], ['/bills', 'Billing', '▤']
];
export function Brand() { return <Link to="/" className="brand"><span aria-hidden="true">ϟ</span>voltline<b>.</b></Link>; }
export function Layout() {
  const { user, signOut } = useAuth();
  const location = useLocation();
  const section = links.find(([path]) => path !== '/' && location.pathname.startsWith(path))?.[1] || 'Overview';
  return <div className="shell"><a className="skip" href="#main">Skip to content</a>
    <aside className="sidebar"><Brand/><nav aria-label="Main navigation">{links.map(([url, label, icon]) =>
      <NavLink key={url} to={url} end={url === '/'}><span aria-hidden="true">{icon}</span>{label}</NavLink>)}</nav>
      <div className="sidebar-foot"><span className="signal"/> EV Charging Network</div>
    </aside>
    <div className="workspace"><div className="topbar"><div className="breadcrumb">Workspace <span>/</span> {section}</div>
      <div className="identity">{isMock && <span className="mode">Mock demo</span>}<span className="avatar">{user.email[0].toUpperCase()}</span><span className="mail">{user.email}</span><button onClick={signOut}>Log out</button></div></div>
      <main id="main" tabIndex={-1}><Outlet /></main>
    </div>
  </div>;
}
