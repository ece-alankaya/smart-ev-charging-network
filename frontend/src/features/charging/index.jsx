import { useCallback, useEffect, useRef, useState } from 'react';
import { Link, useNavigate, useParams, useSearchParams } from 'react-router-dom';
import { useAuth } from '../../app/auth';
import { Action, Badge, Button, Card, Confirm, DataView, Empty, ErrorNotice, Heading, Table, useToast } from '../../components/ui';
import { useNow, usePoll, useResource } from '../../hooks/data';
import { mutationKeys } from '../../services/client';
import { when } from '../../utils/time';
const pending = status => ['STARTING','STOPPING'].includes(status);
function useCommand(path, method, body, success) {
  const {api}=useAuth();
  const [busy,setBusy]=useState(false), [error,setError]=useState(null);
  const lock=useRef(false), keys=useRef(mutationKeys());
  async function run() {
    if (lock.current) return;
    lock.current=true; setBusy(true); setError(null);
    try { const {data}=await api(path,{method,body,key:keys.current.for({path,body})}); keys.current.clear(); success(data); }
    catch(failure) { if (failure.status >= 400 && failure.status < 500) keys.current.clear(); setError(failure); }
    finally { lock.current=false; setBusy(false); }
  }
  return {busy,error,run};
}
export function StartCharging() {
  const [query]=useSearchParams(), navigate=useNavigate();
  const id=Number(query.get('reservationId'));
  const now=useNow();
  const resource=useResource(Number.isSafeInteger(id)&&id>0?'/api/reservations/'+id:null);
  const command=useCommand('/api/charging-sessions/start','POST',{reservationId:id},s=>navigate('/charging/'+s.id));
  return <><Heading title="Start charging" description="Confirm the reservation before starting a simulated session."/>
    {!id?<Empty title="Select a reservation"><Action to="/reservations">My reservations</Action></Empty>:
      <DataView resource={resource}>{r=><Card className="form-card"><h2>Point {r.chargingPointId}</h2>
        <p>Reserved from {when(r.startTime)} to {when(r.endTime)}.</p><Badge value={r.status}/>
        <ErrorNotice error={command.error}/>
        {r.status==='CONFIRMED' && Date.parse(r.startTime)<=now && now<Date.parse(r.endTime)
          ? <div className="actions"><Button onClick={command.run} disabled={command.busy}>{command.busy?'Starting…':'Start session'}</Button></div>
          : <p>This reservation is outside its charging window or no longer confirmed.</p>}
      </Card>}</DataView>}</>;
}
export function ChargingHistory() {
  const resource=useResource('/api/charging-sessions/me');
  return <><Heading title="Charging history" description="Track active sessions and review earlier charges."/>
    <DataView resource={resource}>{rows=>rows.length?<Table columns={['Session','Point','Started','Energy','Status']} rows={rows.map(s=>({id:s.id,cells:[
      <Link to={'/charging/'+s.id}>#{s.id}</Link>,s.chargingPointId,when(s.startedAt),s.energyKwh==null?'—':s.energyKwh+' kWh',<Badge value={s.status}/>]}))}/>:<Empty title="No sessions yet"><Action to="/reservations">My reservations</Action></Empty>}</DataView></>;
}
export function ChargingDetail() {
  const {id}=useParams(), {api}=useAuth(), toast=useToast();
  const path='/api/charging-sessions/'+encodeURIComponent(id), resource=useResource(path);
  const [live,setLive]=useState(null), [pollError,setPollError]=useState(null), [polling,setPolling]=useState(true);
  const [confirm,setConfirm]=useState(false), [now,setNow]=useState(Date.now());
  const data=live?.id===Number(id)?live:resource.data;
  const command=useCommand(path+'/stop','PATCH',undefined,s=>{setLive(s);setConfirm(false);setPolling(true);if(s.status==='COMPLETED') toast('Charging complete');});
  const poll=useCallback(async signal=>{
    try { const {data:s}=await api(path,{signal}); setLive(s); setPollError(null); return pending(s.status); }
    catch(error) { if(!signal.aborted) setPollError(error); return !signal.aborted && [0,503].includes(error.status); }
  },[api,path]);
  usePoll(poll,polling&&pending(data?.status));
  useEffect(()=> { if(data?.status!=='ACTIVE') return; const id=setInterval(()=>setNow(Date.now()),1000);return()=>clearInterval(id); },[data?.status]);
  return <><Heading title={'Charging session #'+id} action={<Action to="/charging" secondary>All sessions</Action>}/>
    <ErrorNotice error={pollError}/><ErrorNotice error={command.error}/>
    <DataView resource={resource}>{()=>data&&<Card className="form-card"><div className="list-row"><h2>Point {data.chargingPointId}</h2><Badge value={data.status}/></div>
      {pending(data.status)&&<div className="notice" role="status">Waiting for the Charging Service to confirm the operation.</div>}
      {data.failureCode&&<div className="notice error" role="alert">{data.failureCode}</div>}
      <dl><dt>Started</dt><dd>{when(data.startedAt)}</dd><dt>{data.status==='ACTIVE'?'Elapsed time (estimate)':'Duration'}</dt><dd>{data.status==='ACTIVE'&&data.startedAt?Math.max(0,Math.floor((now-Date.parse(data.startedAt))/1000))+' s':data.durationSeconds==null?'—':data.durationSeconds+' s'}</dd><dt>Recorded energy</dt><dd>{data.energyKwh==null?'Available after stopping':data.energyKwh+' kWh'}</dd></dl>
      <div className="actions">{pending(data.status)&&<Button className="secondary" onClick={()=>{setLive(null);resource.reload();}}>Refresh status</Button>}
        {data.status==='ACTIVE'&&<Button onClick={()=>setConfirm(true)}>Stop charging</Button>}
        {data.status==='COMPLETED'&&<Action to={'/bills/session/'+id}>View bill</Action>}</div>
      {confirm&&<Confirm title="Stop charging?" text="The Charging Service will finalize this session." busy={command.busy} onClose={()=>setConfirm(false)} onConfirm={async()=>{await command.run();setConfirm(false);}}/>}
    </Card>}</DataView>
  </>;
}
