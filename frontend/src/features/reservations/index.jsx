import { useRef, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useAuth } from '../../app/auth';
import { Action, Badge, Button, Card, Confirm, DataView, Empty, ErrorNotice, Field, Heading, Table, useToast } from '../../components/ui';
import { useNow, useResource } from '../../hooks/data';
import { mutationKeys } from '../../services/client';
import { localInput, money, slot, when } from '../../utils/time';
const reasons = { POINT_UNAVAILABLE: 'This point is out of service.', POINT_IN_USE: 'This point is in use.', RESERVATION_OVERLAP: 'This time slot overlaps an existing reservation.' };
export const canCharge = (r, now) => r.status === 'CONFIRMED' && Date.parse(r.startTime) <= now && now < Date.parse(r.endTime);
export function NewReservation() {
  const [parameters] = useSearchParams();
  const pointId = Number(parameters.get('point'));
  const point = useResource(Number.isSafeInteger(pointId) && pointId > 0 ? '/api/charging-points/'+pointId : null);
  const { api } = useAuth(), navigate = useNavigate(), toast = useToast();
  const [start,setStart] = useState(''), [end,setEnd] = useState('');
  const [result,setResult] = useState(null), [busy,setBusy] = useState(''), [error,setError] = useState(null);
  const flight = useRef(false), keys = useRef(mutationKeys());
  function edit(set, value) { set(value); setResult(null); setError(null); keys.current.clear(); }
  async function act(create) {
    if (flight.current) return;
    flight.current = true; setBusy(create ? 'create' : 'check'); setError(null);
    try {
      const body = { chargingPointId: pointId, ...slot(start,end) };
      if (create) {
        const { data } = await api('/api/reservations', { method:'POST', body, key:keys.current.for(body) });
        toast('Reservation confirmed'); navigate('/reservations/'+data.id);
      } else {
        setResult(null);
        setResult((await api('/api/reservations/availability?' + new URLSearchParams(body))).data);
      }
    } catch (failure) {
      if (create && failure.status === 409) { setResult(null); keys.current.clear(); }
      setError(failure);
    } finally { flight.current = false; setBusy(''); }
  }
  return <><Heading title="Reserve a charging point" description="Times are displayed in your local time zone."/>
    {!pointId ? <Empty title="Choose a charging point"><Action to="/stations">Browse stations</Action></Empty> :
    <DataView resource={point}>{p => <Card className="form-card"><div className="list-row"><h2>Point {p.id}</h2><Badge value={p.status}/></div>
      <p>{p.connectorType} · {p.powerKw} kW · {money(p.pricePerKwh,p.currency)} / kWh</p>
      <form onSubmit={e=>{e.preventDefault(); act(Boolean(result?.available));}}>
        <Field label="Start time" type="datetime-local" min={localInput(Date.now())} required value={start} disabled={!!busy} onChange={e=>edit(setStart,e.target.value)}/>
        <Field label="End time" type="datetime-local" min={start || localInput(Date.now())} required value={end} disabled={!!busy} onChange={e=>edit(setEnd,e.target.value)}/>
        {result && <div className={'notice '+(result.available?'':'warning')} role="status">{result.available ? 'This slot is available.' : reasons[result.reason] || 'This slot is not available.'}</div>}
        <ErrorNotice error={error}/><Button disabled={!!busy}>{busy ? 'Please wait…' : result?.available ? 'Confirm reservation' : 'Check availability'}</Button>
      </form></Card>}</DataView>}</>;
}
export function Reservations() {
  const resource = useResource('/api/reservations/me');
  return <><Heading title="My reservations" description="Manage upcoming slots and view your reservation history." action={<Action to="/stations">Find a station</Action>}/>
    <DataView resource={resource}>{rows=>rows.length?<Table columns={['Reservation','Charging point','Start time','Status']} rows={rows.map(r=>({id:r.id,cells:[<Link to={'/reservations/'+r.id}>#{r.id}</Link>,r.chargingPointId,when(r.startTime),<Badge value={r.status}/>] }))}/>:<Empty title="No reservations yet"><Action to="/stations">Browse stations</Action></Empty>}</DataView></>;
}
export function ReservationDetail() {
  const {id}=useParams(), {api}=useAuth(), toast=useToast();
  const now=useNow();
  const path='/api/reservations/'+encodeURIComponent(id), resource=useResource(path);
  const [confirm,setConfirm]=useState(false), [busy,setBusy]=useState(false), [error,setError]=useState(null);
  const flight=useRef(false);
  async function cancel() {
    if (flight.current) return;
    flight.current=true; setBusy(true); setError(null);
    try { await api(path+'/cancel',{method:'PATCH'}); toast('Reservation cancelled'); resource.reload(); }
    catch (failure) { setError(failure); }
    finally { flight.current=false; setBusy(false); setConfirm(false); }
  }
  return <><Heading title={'Reservation #'+id} action={<Action to="/reservations" secondary>History</Action>}/>
    <ErrorNotice error={error}/><DataView resource={resource}>{r=><Card className="form-card"><div className="list-row"><h2>Point {r.chargingPointId}</h2><Badge value={r.status}/></div>
      <dl><dt>Start</dt><dd>{when(r.startTime)}</dd><dt>End</dt><dd>{when(r.endTime)}</dd><dt>Rate</dt><dd>{money(r.pricePerKwh,r.currency)} / kWh</dd></dl>
      <div className="actions">{r.status==='CONFIRMED' && Date.parse(r.endTime)>now && <Button className="secondary" onClick={()=>setConfirm(true)}>Cancel reservation</Button>}
      {canCharge(r, now) && <Action to={'/charging/new?reservationId='+r.id}>Start charging</Action>}</div>
      {confirm && <Confirm title="Cancel reservation?" text="This will release your charging slot." busy={busy} onClose={()=>setConfirm(false)} onConfirm={cancel}/>}
    </Card>}</DataView></>;
}
