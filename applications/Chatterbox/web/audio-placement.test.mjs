import test from 'node:test';
import assert from 'node:assert/strict';
import {authorizeBrowserAudio,runBrowserAudio} from './audio-placement.mjs';
const rule=(mode)=>({mode,fallback:false,network:'UNMETERED_ONLY',allow_background:false,max_transfer_bytes:1000,max_local_memory_bytes:500});
const profile={version:1,rules:{FIELD:rule('LOCAL_ONLY'),MIX:rule('LOCAL_ONLY'),SYNTHESIS:rule('SERVER_ONLY'),AUDIO_ARTIFACT:rule('SERVER_ONLY')}};
const local={verified:true,foreground:true,memory:100,availableMemory:500};
const remote={verified:true,foreground:true,connected:true,metered:false,remoteConsent:true,bytes:900};
test('local computation and remote artifact are independent',()=>{
  assert.equal(authorizeBrowserAudio(profile,'MIX','LOCAL',local).bytes,0);
  assert.equal(authorizeBrowserAudio(profile,'AUDIO_ARTIFACT','SERVER',remote).bytes,900);
  assert.throws(()=>authorizeBrowserAudio(profile,'MIX','SERVER',remote));
});
test('deny unknown adapter, metered, background, wake, paid and oversize',()=>{
  for(const extra of [{verified:false},{metered:true},{foreground:false},{wake:true},{paid:true},{bytes:1001},{remoteConsent:false},{connected:false}])
    assert.throws(()=>authorizeBrowserAudio(profile,'AUDIO_ARTIFACT','SERVER',{...remote,...extra}));
  assert.throws(()=>authorizeBrowserAudio(profile,'MIX','LOCAL',{...local,memory:501}));
});
test('legacy rule and no dispatch after refusal or retry after failure',async()=>{
  const old={version:1,rules:{MIX:rule('SERVER_ONLY')}};
  assert.equal(authorizeBrowserAudio(old,'AUDIO_ARTIFACT','SERVER',remote).site,'SERVER');
  let calls=0;
  await assert.rejects(runBrowserAudio(profile,'AUDIO_ARTIFACT','SERVER',{...remote,remoteConsent:false},()=>{calls++}));
  assert.equal(calls,0);
  await assert.rejects(runBrowserAudio(profile,'AUDIO_ARTIFACT','SERVER',remote,()=>{calls++;throw Error('failed')}));
  assert.equal(calls,1);
});

import {Oxygen,boundedWav,inspectWav} from './oxygen.mjs';
const pcm=()=>{
  const a=new Uint8Array(48),v=new DataView(a.buffer);
  const tag=(at,s)=>a.set(new TextEncoder().encode(s),at);
  tag(0,"RIFF");v.setUint32(4,40,true);tag(8,"WAVE");tag(12,"fmt ");
  v.setUint32(16,16,true);v.setUint16(20,1,true);v.setUint16(22,1,true);
  v.setUint32(24,24000,true);v.setUint32(28,48000,true);v.setUint16(32,2,true);v.setUint16(34,16,true);
  tag(36,"data");v.setUint32(40,4,true);return a;
};
const wavResponse=(bytes,headers={})=>new Response(bytes,{headers:{"Content-Type":"audio/wav",...headers}});
test('reviewed audio byte and decode budgets refuse before playback',async()=>{
  const bytes=pcm(),view=new DataView(bytes.buffer);
  assert.equal(inspectWav(bytes.buffer).frames,2);
  assert.equal(inspectWav(bytes.buffer).estimatedBytes,120);
  await assert.rejects(boundedWav(wavResponse(bytes),48,48,119),/memory allowance/);
  await assert.rejects(boundedWav(wavResponse(bytes,{"Content-Length":"49"}),48,48),/length/);
  await assert.rejects(boundedWav(wavResponse(bytes.subarray(0,47)),48,48),/length/);
  view.setUint32(40,0xffffffff,true);
  await assert.rejects(boundedWav(wavResponse(bytes),48,48),/chunk length/);
  view.setUint32(40,4,true);view.setUint16(20,3,true);
  await assert.rejects(boundedWav(wavResponse(bytes),48,48),/PCM16/);
});
test('oversized streaming body cancels without reading more',async()=>{
  let canceled=false;
  const body=new ReadableStream({start(c){c.enqueue(new Uint8Array(49));},cancel(){canceled=true;}});
  await assert.rejects(boundedWav(wavResponse(body),48,48),/transfer limit/);
  assert.equal(canceled,true);
});
test('explicit transport pins reviewed size and identity, no alternate dispatch',async()=>{
  const stream="11111111-1111-1111-1111-111111111111",id="22222222-2222-2222-2222-222222222222";
  const revision="a".repeat(64),cache_key="b".repeat(64);
  const meta={ready:true,id,revision,cache_key,bytes:48};let calls=0;
  const client=new Oxygen("https://example.com","c".repeat(64),async(url,options)=>{
    if(url.pathname==="/v1/status")return new Response('{"api_version":1}');
    if(url.pathname==="/v1/events/cursor")return new Response(JSON.stringify({stream,cursor:0}));
    calls++;
    assert.equal(url.searchParams.get("id"),id);assert.equal(url.searchParams.get("revision"),revision);
    assert.equal(url.searchParams.get("cache_key"),cache_key);assert.equal(options.headers["X-Oxygen-Stream"],stream);
    assert.equal(options.redirect,"error");return wavResponse(pcm());
  });
  await client.connect();
  assert.throws(()=>client.audio(meta,47),/allowance/);
  assert.throws(()=>client.audio({...meta,bytes:undefined},48),/allowance/);
  assert.throws(()=>client.audio({...meta,revision:"bad"},48),/metadata/);
  assert.equal(calls,0);
  assert.equal((await client.audio(meta,48,120)).byteLength,48);
  await assert.rejects(client.audio(meta,48,119),/memory allowance/);
  assert.equal(calls,2);client.close();
});
