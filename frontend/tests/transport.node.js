import test from 'node:test';
import assert from 'node:assert/strict';
import { ApiError, createClient, mutationKeys } from '../src/services/client.js';
import { slot } from '../src/utils/time.js';
import { stations, points } from '../src/mocks/fixtures.js';

test('slot preserves ISO UTC and enforces time boundaries', () => {
  const now = Date.parse('2030-01-01T10:00:00Z');
  assert.deepEqual(slot('2030-01-01T10:00:00Z', '2030-01-01T12:00:00Z', now),
    {startTime:'2030-01-01T10:00:00.000Z',endTime:'2030-01-01T12:00:00.000Z'});
  assert.throws(()=>slot('2030-01-01T09:59:59Z','2030-01-01T10:30:00Z',now),/future/);
  assert.throws(()=>slot('2030-01-01T10:00:00Z','2030-01-01T12:00:01Z',now),/two hours/);
  assert.throws(()=>slot('2030-01-16T10:00:00Z','2030-01-16T10:30:00Z',now),/14 days/);
});
test('keys are reused on safe retry and rotated on changed payload', () => {
  let counter=0;
  const keys=mutationKeys(()=>++counter);
  assert.equal(keys.for({p:101}), keys.for({p:101}));
  assert.equal(keys.for({p:102}),2);
  keys.clear();
  assert.equal(keys.for({p:102}),3);
});
test('client clears a 401 once and preserves correlated 403/503 without retry', async () => {
  const original=globalThis.fetch;
  let count=0, cleared=0, status=401;
  globalThis.fetch=async(url,options)=>{
    count++;
    assert.equal(options.headers.Authorization,'Bearer test-only');
    assert.equal(options.headers['Idempotency-Key'],'fixture-key');
    return new Response(JSON.stringify({code:'TEST',message:'Fixture'}),{status,headers:{'X-Request-Id':'fixture-request','Retry-After':'5'}});
  };
  try {
    const api=createClient({token:()=> 'test-only',unauthenticated:()=>cleared++});
    for(status of [401,403,503]) {
      await assert.rejects(api('/api/reservations',{method:'POST',key:'fixture-key',body:{}}),
        error=>error instanceof ApiError&&error.status===status&&error.requestId==='fixture-request'&&error.retryAfter==='5');
    }
    assert.equal(count,3);assert.equal(cleared,1);
  } finally {globalThis.fetch=original;}
});
test('client times out without replaying a mutation',async()=>{
  const original=globalThis.fetch;
  let count=0;
  const keepAlive=setTimeout(()=>{},100);
  globalThis.fetch=(_url,{signal})=>new Promise((_resolve,reject)=>{
    count++;signal.addEventListener('abort',()=>reject(signal.reason),{once:true});
  });
  try {
    await assert.rejects(createClient({timeout:5})('/api/reservations',{method:'POST',body:{}}),
      error=>error.code==='TIMEOUT');
    assert.equal(count,1);
  } finally {clearTimeout(keepAlive);globalThis.fetch=original;}
});

test('station fixtures match the final Station Service seed values', () => {
  assert.deepEqual(stations.map(({id,name,city,address,latitude,longitude,imageKey})=>
    [id,name,city,address,latitude,longitude,imageKey]), [
    [1,'Levent Hotel Charging Station','Istanbul','Büyükdere Caddesi, Levent, Beşiktaş',41.0815,29.011,'levent-hotel'],
    [2,'Moda Park & Charge','Istanbul','Moda Sahil Parkı, Kadıköy',40.985,29.0285,'moda-coast'],
    [3,'Ataşehir Shopping Mall Charging Station','Istanbul','Barbaros Mahallesi, Batı Ataşehir',40.9923,29.1244,'atasehir-mall']
  ]);
  assert.deepEqual(points.map(({id,stationId,connectorType,powerKw,pricePerKwh,currency,status,available})=>
    [id,stationId,connectorType,powerKw,pricePerKwh,currency,status,available]), [
    [101,1,'TYPE_2',22,7.5,'TRY','AVAILABLE',true],
    [102,1,'CCS',120,10.5,'TRY','AVAILABLE',true],
    [103,1,'CCS',150,11,'TRY','AVAILABLE',true],
    [104,2,'TYPE_2',22,7.5,'TRY','AVAILABLE',true],
    [105,3,'CCS',180,11,'TRY','AVAILABLE',true]
  ]);
});
