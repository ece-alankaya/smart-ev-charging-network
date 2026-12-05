import { http, HttpResponse, delay } from 'msw';
import { stations, points, firstIds } from './fixtures';
import { slot } from '../utils/time';

export function createHandlers({ now = Date.now, transitionMs = 1400, billingMs = 3200, faults = {} } = {}) {
  const users = new Map(), tokens = new Map(), reservations = [], sessions = [], bills = [];
  const repeats = new Map();
  let userId = firstIds.user, reservationId = firstIds.reservation, sessionId = firstIds.session, billId = firstIds.bill;
  const iso = time => new Date(time).toISOString();
  const fail = (status, code, message) => ({ status, error: { status, code, message } });
  const missing = () => fail(404,'NOT_FOUND','Resource not found.');
  const invalid = message => fail(400,'INVALID_REQUEST',message);
  const conflict = (code,message) => fail(409,code,message);
  const success = (data,status=200,headers={}) => ({data,status,headers});
  const statusNames = {400:'Bad Request',401:'Unauthorized',403:'Forbidden',404:'Not Found',409:'Conflict',503:'Service Unavailable'};
  const find = (rows,id) => rows.find(row=>row.id===Number(id));

  function json(request, result) {
    const requestId = request.headers.get('X-Request-Id') || crypto.randomUUID();
    const headers = { ...result.headers, 'X-Request-Id': requestId };
    return HttpResponse.json(result.error ? {
      ...result.error, timestamp:iso(now()), error:statusNames[result.status], path:new URL(request.url).pathname
    } : result.data, { status:result.status, headers });
  }
  function route(method,path,handler,requiresUser=false) {
    return http[method]('*/api'+path, async ({request,params})=>{
      const fault = faults[method.toUpperCase()+' /api'+path];
      if (fault === 'timeout') { await delay(11000); }
      if (fault === 503) return json(request,fail(503,'DEPENDENCY_UNAVAILABLE','A mock dependency is unavailable.'));
      let user;
      if (requiresUser) {
        user=tokens.get(request.headers.get('Authorization'));
        if (!user) return json(request,fail(401,'UNAUTHENTICATED','Sign in to continue.'));
      }
      let body;
      if(request.headers.get('Content-Type')?.includes('application/json')) {
        try {body=await request.json();} catch {return json(request,invalid('Invalid JSON body.'));}
      }
      advance();
      return json(request,handler({request,params,body,user,url:new URL(request.url)}));
    });
  }
  function owned(record,user) {
    return !record ? missing() : record.userId!==user.id ? fail(403,'FORBIDDEN','You do not own this resource.') : null;
  }
  function view(row) { const {readyAt,billAt,...data}=row; return data; }
  function recent(rows,user) {return rows.filter(row=>row.userId===user.id).slice().reverse().map(view);}
  function idempotent(context, action) {
    const {request,user,body}=context;
    const key=request.headers.get('Idempotency-Key');
    if(!key||!/^([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$/i.test(key))return invalid('A UUID Idempotency-Key is required.');
    const scope=user.id+'|'+request.method+'|'+new URL(request.url).pathname+'|'+key;
    const signature=JSON.stringify(body);
    const previous=repeats.get(scope);
    if(previous)return previous.signature===signature?previous.result:conflict('IDEMPOTENCY_KEY_REUSED','This key belongs to a different request.');
    const result=action();
    if(result.status<300||result.status===409)repeats.set(scope,{signature,result:structuredClone(result)});
    return result;
  }
  function advance() {
    const time=now();
    for(const r of reservations) if(r.status==='CONFIRMED'&&Date.parse(r.endTime)<=time)r.status='EXPIRED';
    for(const s of sessions) {
      if(s.status==='STARTING'&&s.readyAt<=time) { s.startedAt=iso(s.readyAt);s.status='ACTIVE'; }
      if(s.status==='STOPPING'&&s.readyAt<=time) {
        s.status='COMPLETED';s.billAt=s.readyAt+billingMs;
        const r=find(reservations,s.reservationId);
        r.status='COMPLETED';r.updatedAt=iso(time);
      }
      if(s.status==='COMPLETED'&&s.billAt<=time&&!bills.some(b=>b.sessionId===s.id)) {
        bills.push({id:billId++,sessionId:s.id,reservationId:s.reservationId,userId:s.userId,energyKwh:s.energyKwh,
          pricePerKwh:s.pricePerKwh,currency:s.currency,amount:Number((s.energyKwh*s.pricePerKwh).toFixed(2)),
          status:'UNPAID',createdAt:iso(time),paidAt:null});
      }
    }
  }
  function availability(pointId,startTime,endTime) {
    const point=find(points,pointId);
    if(!point)return missing();
    try {slot(startTime,endTime,now());} catch(error){return invalid(error.message);}
    let reason=null;
    if(!point.available)reason='POINT_UNAVAILABLE';
    else if(reservations.some(r=>r.chargingPointId===point.id&&r.status==='IN_USE'))reason='POINT_IN_USE';
    else if(reservations.some(r=>r.chargingPointId===point.id&&r.status==='CONFIRMED'&&r.startTime<endTime&&r.endTime>startTime))reason='RESERVATION_OVERLAP';
    return success({chargingPointId:point.id,startTime,endTime,available:!reason,reason});
  }
  function credentials(body) {
    const email=body?.email?.trim().toLowerCase();
    const size=new TextEncoder().encode(body?.password||'').length;
    return email && email.length<=254 && /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email) && size>=8 && size<=72 ? email : null;
  }

  return [
    route('post','/auth/register',({body})=>{
      const email=credentials(body);
      if(!email)return invalid('Enter a valid email and password.');
      if(users.has(email))return conflict('EMAIL_EXISTS','This email is already registered.');
      const user={id:userId++,email,role:'USER'};
      users.set(email,{user,password:body.password});
      return success(user,201,{Location:'/api/auth/me'});
    }),
    route('post','/auth/login',({body})=>{
      const account=users.get(credentials(body));
      if(!account||account.password!==body.password)return fail(401,'UNAUTHENTICATED','Invalid email or password.');
      const accessToken='mock-'+crypto.randomUUID();
      tokens.set('Bearer '+accessToken,account.user);
      return success({accessToken,tokenType:'Bearer',expiresIn:3600});
    }),
    route('get','/auth/me',({user})=>success(user),true),
    route('get','/stations',({url})=>{
      const loc=url.searchParams.get('location')?.toLowerCase(), connector=url.searchParams.get('connectorType'),
        available=url.searchParams.get('available');
      if((connector&&!['TYPE_2','CCS','CHADEMO'].includes(connector))||(available&&!['true','false'].includes(available)))return invalid('Invalid station filter.');
      return success(stations.filter(s=>(!loc||[s.name,s.city,s.address].some(v=>v.toLowerCase().includes(loc)))&&
        ((!connector&&!available)||s.chargingPoints.some(p=>(!connector||p.connectorType===connector)&&(!available||String(p.available)===available)))));
    }),
    route('get','/stations/:id',({params})=>find(stations,params.id)?success(find(stations,params.id)):missing()),
    route('get','/stations/:id/charging-points',({params})=>find(stations,params.id)?success(find(stations,params.id).chargingPoints):missing()),
    route('get','/charging-points/:id',({params})=>find(points,params.id)?success(find(points,params.id)):missing()),
    route('get','/reservations/availability',({url})=>availability(Number(url.searchParams.get('chargingPointId')),url.searchParams.get('startTime'),url.searchParams.get('endTime')),true),
    route('get','/reservations/me',({user})=>success(recent(reservations,user)),true),
    route('get','/reservations/:id',({params,user})=>{const r=find(reservations,params.id);return owned(r,user)||success(r);},true),
    route('post','/reservations',context=>idempotent(context,()=>{
      const {body,user}=context;
      if(!body||!Number.isSafeInteger(body.chargingPointId)||body.chargingPointId<=0)return invalid('Choose a charging point.');
      const check=availability(body.chargingPointId,body.startTime,body.endTime);
      if(check.error)return check;
      if(!check.data.available)return conflict(check.data.reason,'The point is not available for this slot.');
      const point=find(points,body.chargingPointId), time=iso(now());
      const row={id:reservationId++,userId:user.id,stationId:point.stationId,chargingPointId:point.id,startTime:body.startTime,
        endTime:body.endTime,status:'CONFIRMED',pricePerKwh:point.pricePerKwh,currency:point.currency,createdAt:time,updatedAt:time};
      reservations.push(row);
      return success(row,201,{Location:'/api/reservations/'+row.id});
    }),true),
    route('patch','/reservations/:id/cancel',({params,user})=>{
      const row=find(reservations,params.id), denied=owned(row,user);if(denied)return denied;
      if(row.status==='CANCELLED')return success(row);
      if(row.status!=='CONFIRMED')return conflict('INVALID_RESERVATION_STATE','This reservation cannot be cancelled.');
      row.status='CANCELLED';row.updatedAt=iso(now());return success(row);
    },true),
    route('get','/charging-sessions/me',({user})=>success(recent(sessions,user)),true),
    route('get','/charging-sessions/:id',({params,user})=>{const s=find(sessions,params.id);return owned(s,user)||success(view(s));},true),
    route('post','/charging-sessions/start',context=>idempotent(context,()=>{
      const {body,user}=context,r=find(reservations,body?.reservationId),denied=owned(r,user);if(denied)return denied;
      if(sessions.some(s=>s.reservationId===r.id&&s.status!=='FAILED'))return conflict('SESSION_ALREADY_EXISTS','This reservation already has a session.');
      if(r.status!=='CONFIRMED')return conflict('INVALID_RESERVATION_STATE','This reservation is not confirmed.');
      if(Date.parse(r.startTime)>now()||Date.parse(r.endTime)<=now())return conflict('OUTSIDE_RESERVATION_WINDOW','This reservation is outside its charging window.');
      if(reservations.some(row=>row.chargingPointId===r.chargingPointId&&row.status==='IN_USE'))return conflict('POINT_IN_USE','The point is already in use.');
      const s={id:sessionId++,reservationId:r.id,userId:user.id,stationId:r.stationId,chargingPointId:r.chargingPointId,
        status:'STARTING',startedAt:null,endedAt:null,durationSeconds:null,energyKwh:null,pricePerKwh:r.pricePerKwh,currency:r.currency,
        failureCode:null,createdAt:iso(now()),readyAt:now()+transitionMs};
      r.status='IN_USE';r.updatedAt=iso(now());sessions.push(s);
      return success(view(s),202,{Location:'/api/charging-sessions/'+s.id,'Retry-After':'2'});
    }),true),
    route('patch','/charging-sessions/:id/stop',context=>idempotent(context,()=>{
      const s=find(sessions,context.params.id),denied=owned(s,context.user);if(denied)return denied;
      if(s.status==='COMPLETED')return success(view(s));
      if(s.status==='ACTIVE'){
        s.status='STOPPING';s.endedAt=iso(now());s.durationSeconds=Math.max(0,Math.floor((now()-Date.parse(s.startedAt))/1000));
        s.energyKwh=Number((s.durationSeconds*find(points,s.chargingPointId).powerKw/3600).toFixed(3));s.readyAt=now()+transitionMs;
      }
      if(s.status!=='STOPPING')return conflict('INVALID_SESSION_STATE','Only active charging can be stopped.');
      return success(view(s),202,{Location:'/api/charging-sessions/'+s.id,'Retry-After':'2'});
    }),true),
    route('get','/bills/me',({user})=>success(recent(bills,user)),true),
    route('get','/bills/by-session/:id',({params,user})=>{
      const s=find(sessions,params.id),denied=owned(s,user);if(denied)return denied;
      const bill=bills.find(b=>b.sessionId===s.id);return bill?success(bill):missing();
    },true),
    route('get','/bills/:id',({params,user})=>{const b=find(bills,params.id);return owned(b,user)||success(b);},true),
    route('post','/bills/:id/pay',context=>idempotent(context,()=>{
      const b=find(bills,context.params.id),denied=owned(b,context.user);if(denied)return denied;
      if(b.status!=='PAID'){b.status='PAID';b.paidAt=iso(now());}
      return success(b);
    }),true)
  ];
}
