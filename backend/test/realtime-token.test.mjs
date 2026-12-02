import test from 'node:test';
import assert from 'node:assert/strict';
import handler from '../api/realtime-token.mjs';
function response() { return { headers:{}, setHeader(k,v){this.headers[k]=v;}, status(n){this.code=n;return this;}, json(v){this.body=v;return this;} }; }
test('voice token endpoint handles authentication and upstream failures without leaking keys', async () => {
 const oldFetch=global.fetch;
 const oldKey=process.env.OPENAI_API_KEY, oldToken=process.env.BRIAN_APP_TOKEN;
 try {
  process.env.OPENAI_API_KEY='server-test-secret';process.env.BRIAN_APP_TOKEN='app-test-secret';
  let calls=0;
  global.fetch=async (_url, options)=>{calls++;const data=JSON.parse(options.body);
   assert.equal(data.session.audio.input.format.rate,24000);
   assert.equal(data.expires_after.seconds,60);
   assert.equal(data.session.tools[0].name,'control_home_device');
   return {ok:true,json:async()=>({value:'temporary-test-secret',expires_at:123})};};
  let res=response();await handler({method:'GET',headers:{}},res);assert.equal(res.code,405);
  res=response();await handler({method:'POST',headers:{'x-brian-token':'wrong'}},res);assert.equal(res.code,401);assert.equal(calls,0);
  res=response();await handler({method:'POST',headers:{'x-brian-token':'app-test-secret'}},res);
  assert.equal(res.code,200);assert.equal(res.headers['Cache-Control'],'no-store');assert.equal(res.body.value,'temporary-test-secret');
  assert.ok(!JSON.stringify(res.body).includes('server-test-secret'));
  global.fetch=async()=>({ok:false});res=response();await handler({method:'POST',headers:{'x-brian-token':'app-test-secret'}},res);assert.equal(res.code,502);
  global.fetch=async()=>({ok:true,json:async()=>({})});res=response();await handler({method:'POST',headers:{'x-brian-token':'app-test-secret'}},res);assert.equal(res.code,502);
  delete process.env.OPENAI_API_KEY;res=response();await handler({method:'POST',headers:{}},res);assert.equal(res.code,503);
 } finally {global.fetch=oldFetch;for(const [k,v] of [['OPENAI_API_KEY',oldKey],['BRIAN_APP_TOKEN',oldToken]]) {if(v===undefined) delete process.env[k];else process.env[k]=v;}}
});
