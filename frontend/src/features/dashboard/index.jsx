import { Link } from 'react-router-dom';
import { useAuth } from '../../app/auth';
import { Action, Badge, Card, DataView, Heading } from '../../components/ui';
import { useResource } from '../../hooks/data';
import { money, when } from '../../utils/time';
export function Dashboard() {
  const { user } = useAuth();
  const reservations = useResource('/api/reservations/me');
  const charging = useResource('/api/charging-sessions/me');
  const bills = useResource('/api/bills/me');
  const upcoming = reservations.data?.filter(r => r.status === 'CONFIRMED' && Date.parse(r.endTime) > Date.now());
  const active = charging.data?.filter(s => ['STARTING','ACTIVE','STOPPING'].includes(s.status));
  return <><Heading title="Charging overview" description={'Welcome back, ' + user.email.split('@')[0] + '.'}/>
    <section className="hero"><div><h2>Your next charge starts here.</h2><p>Find a charging point, reserve a time and get back on the road.</p><Action to="/stations">Explore stations <span aria-hidden="true">↗</span></Action></div><div className="station-graphic" aria-hidden="true"><span>ϟ</span></div></section>
    <div className="stats">{[['Upcoming reservations', upcoming?.length, '/reservations'], ['Charging sessions', active?.length, '/charging'], ['Unpaid bills', bills.data?.filter(b=>b.status==='UNPAID').length, '/bills']].map(([label,value,to]) =>
      <Link className="card stat" key={to} to={to}><span>{label}</span><strong>{value ?? '—'}</strong><span aria-hidden="true">↗</span></Link>)}</div>
    <div className="grid two"><Card><h3>Upcoming reservations</h3><DataView resource={reservations}>{() => upcoming.length ?
      upcoming.slice(0,3).map(r => <Link className="list-row" key={r.id} to={'/reservations/'+r.id}><span>Point {r.chargingPointId}<small>{when(r.startTime)}</small></span><Badge value={r.status}/></Link>)
      : <p className="muted">No upcoming reservations.</p>}</DataView></Card>
    <Card><h3>Active charging</h3><DataView resource={charging}>{() => active.length ? active.map(s =>
      <Link className="list-row" key={s.id} to={'/charging/'+s.id}><span>Session #{s.id}</span><Badge value={s.status}/></Link>)
      : <p className="muted">No active charging sessions.</p>}</DataView></Card>
    <Card><h3>Recent bills</h3><DataView resource={bills}>{rows => rows.length ? rows.slice(0,3).map(b =>
      <Link className="list-row" key={b.id} to={'/bills/'+b.id}><span>Bill #{b.id}</span><strong>{money(b.amount,b.currency)}</strong></Link>)
      : <p className="muted">No bills yet.</p>}</DataView></Card></div>
  </>;
}
