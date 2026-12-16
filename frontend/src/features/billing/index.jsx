import { useCallback, useRef, useState } from 'react';
import { Link, Navigate, useParams } from 'react-router-dom';
import { useAuth } from '../../app/auth';
import { Action, Badge, Button, Card, Confirm, DataView, Empty, ErrorNotice, Heading, Table, useToast } from '../../components/ui';
import { usePoll, useResource } from '../../hooks/data';
import { mutationKeys } from '../../services/client';
import { money, when } from '../../utils/time';
export function Bills() {
  const resource=useResource('/api/bills/me');
  return <><Heading title="My bills" description="Review completed charging costs and simulated payments."/>
    <DataView resource={resource}>{rows=>rows.length?<Table columns={['Bill','Session','Energy','Amount','Status']} rows={rows.map(b=>({id:b.id,cells:[
      <Link to={'/bills/'+b.id}>#{b.id}</Link>,b.sessionId,b.energyKwh+' kWh',money(b.amount,b.currency),<Badge value={b.status}/>]}))}/>:<Empty title="No bills yet">Bills are generated after charging ends.</Empty>}</DataView></>;
}
export function PendingBill() {
  const {sessionId}=useParams(), {api}=useAuth();
  const path='/api/bills/by-session/'+encodeURIComponent(sessionId);
  const resource=useResource(path), [bill,setBill]=useState(null), [error,setError]=useState(null);
  const poll=useCallback(async signal=>{
    try {const {data}=await api(path,{signal});if(!signal.aborted)setBill(data);return {again:false};}
    catch(failure){if(signal.aborted)return {again:false};if([404,0,503].includes(failure.status))return {again:true,retryAfter:failure.retryAfter};setError(failure);return {again:false};}
  },[api,path]);
  const waiting=resource.error?.status===404&&!error&&!bill;
  const polling=usePoll(poll,waiting,{initialRetryAfter:resource.error?.retryAfter});
  if(bill||resource.data)return <Navigate replace to={'/bills/'+(bill||resource.data).id}/>;
  return <><Heading title="Charging bill" description={'Session #'+sessionId}/>
    {waiting?<Card><h2>Bill pending</h2><p>{polling==='paused'?'Automatic checks paused. Use Check again to look for your bill.':'Your session has ended. The final bill is being prepared.'}</p><Button onClick={resource.reload}>Check again</Button></Card>:
      error?<ErrorNotice error={error} retry={()=>{setError(null);resource.reload();}}/>:<DataView resource={resource}>{()=>null}</DataView>}</>;
}
export function BillDetail() {
  const {id}=useParams(), {api}=useAuth(), toast=useToast();
  const path='/api/bills/'+encodeURIComponent(id), resource=useResource(path);
  const [paid,setPaid]=useState(null), [error,setError]=useState(null), [confirm,setConfirm]=useState(false), [busy,setBusy]=useState(false);
  const keys=useRef(mutationKeys()), flight=useRef(false);
  async function pay() {
    if(flight.current)return;
    flight.current=true;setBusy(true);setError(null);
    try {setPaid((await api(path+'/pay',{method:'POST',key:keys.current.for(path)})).data);keys.current.clear();toast('Simulated payment successful');}
    catch(failure){if(failure.status>=400&&failure.status<500)keys.current.clear();setError(failure);}
    finally{flight.current=false;setBusy(false);setConfirm(false);}
  }
  return <><Heading title={'Bill #'+id} action={<Action to="/bills" secondary>All bills</Action>}/><ErrorNotice error={error}/>
    <DataView resource={resource}>{original=>{const b=paid?.id===original.id?paid:original;return <Card className="form-card">
      <div className="list-row"><h2>{money(b.amount,b.currency)}</h2><Badge value={b.status}/></div>
      <dl><dt>Session</dt><dd><Link to={'/charging/'+b.sessionId}>#{b.sessionId}</Link></dd><dt>Energy</dt><dd>{b.energyKwh} kWh</dd><dt>Rate</dt><dd>{money(b.pricePerKwh,b.currency)} / kWh</dd><dt>Issued</dt><dd>{when(b.createdAt)}</dd><dt>Paid</dt><dd>{when(b.paidAt)}</dd></dl>
      {b.status==='UNPAID'&&<Button onClick={()=>setConfirm(true)}>Simulate payment</Button>}
      {b.status==='PAID'&&<p className="notice" role="status">Payment successful.</p>}
      {confirm&&<Confirm title="Confirm simulated payment?" text="No real money or payment details are required." busy={busy} onClose={()=>setConfirm(false)} onConfirm={pay}/>}
    </Card>;}}</DataView></>;
}
