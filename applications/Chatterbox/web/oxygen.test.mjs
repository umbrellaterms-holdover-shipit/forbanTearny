import test from "node:test";
import assert from "node:assert/strict";
import {Oxygen,command,endpoint,passage,Failure,hash,documentRead,noteCommand,attachment,attachmentLocators,Recovery,Writes,graphUpdate,boundedWav} from "./oxygen.mjs";
const stream="11111111-1111-1111-1111-111111111111";
const key="22222222-2222-2222-2222-222222222222";
const token="a".repeat(64);
const reply=(row,status=200)=>new Response(JSON.stringify(row),{status});
test("trusted origin",()=>{
  assert.equal(endpoint("http://127.0.0.1:8765"),"http://127.0.0.1:8765");
  assert.throws(()=>endpoint("http://example.com"));assert.throws(()=>endpoint("https://example.com/path"));assert.throws(()=>endpoint("https://a:b@example.com"));
});
test("auth, bound stream, exact retry and cursor",async()=>{
  const writes=[];
  const c=new Oxygen("https://example.com",token,async(url,options)=>{
    assert.equal(options.headers.Authorization,"Bearer "+token);assert.equal(options.redirect,"error");assert.equal(options.credentials,"omit");
    if(url.pathname==="/v1/status")return reply({api_version:1});
    if(url.pathname==="/v1/events/cursor")return reply({stream,cursor:0});
    assert.equal(options.headers["X-Oxygen-Stream"],stream);
    if(url.pathname==="/v1/events")return reply({stream,cursor:1,events:[{stream,sequence:1,type:"resource.changed"}]});
    if(url.pathname==="/v1/note"&&options.method==="GET"){assert.equal(url.searchParams.get("path"),"A & B.md");return reply({});}
    writes.push([options.headers["Idempotency-Key"],options.body]);return reply({ok:true});
  });
  const initial=await c.connect();assert.equal(initial.cursor.sequence,0);
  assert.equal((await c.events(initial.cursor)).cursor.sequence,1);
  await c.get("/v1/note",{path:"A & B.md"});
  const cmd=command("PUT","/v1/note",{text:"example"},key);
  await c.send(cmd);await c.send(cmd);assert.deepEqual(writes[0],writes[1]);c.close();
  await assert.rejects(c.get("/v1/status"),/Disconnected/);
});
test("reject wrong stream and gaps",async()=>{
  let phase=0;
  const c=new Oxygen("https://example.com",token,async(url)=>{
    if(url.pathname==="/v1/status")return reply({api_version:1});
    if(url.pathname==="/v1/events/cursor")return reply({stream:phase===2?key:stream,cursor:0});
    return reply({stream,cursor:2,events:[{stream,sequence:2,type:"gap"}]});
  });
  const initial=await c.connect();await assert.rejects(c.events(initial.cursor),/Discontinuous/);
  phase=2;await assert.rejects(c.cursor(),e=>e instanceof Failure&&e.code==="vault_identity_changed");c.close();
});
test("revision-checked UTF-16 passages",()=>{
  const row={evidence:{path:"A.md",revision:token,start:0,end:2,total:2,text:"😀"}};
  assert.equal(passage(row,"A.md",0).text,"😀");
  assert.throws(()=>passage(row,"A.md",0,"b".repeat(64)));
  assert.throws(()=>passage(row,"A.md",1));
});

test("full document assembly and stale or oversized read",async()=>{
  const text="😀 exact\n".repeat(5000),rev=await hash(text);
  let calls=0;
  const stub={get:async(route,{path,offset,limit})=>{calls++;const part=text.slice(offset,offset+limit);return {evidence:{path,revision:rev,start:offset,end:offset+part.length,total:text.length,text:part}}}};
  const doc=await documentRead(stub,"A.md");assert.equal(doc.text,text);assert.ok(calls>1);
  assert.equal(JSON.parse(noteCommand(doc,"A.md","replacement",key).body).revision,rev);
  assert.throws(()=>noteCommand({...doc,complete:false},"A.md","partial",key));
  const large=await documentRead({get:async()=>({evidence:{path:"A.md",revision:rev,start:0,end:1,total:300000,text:"x"}})},"A.md");
  assert.equal(large.complete,false);
  let i=0;
  await assert.rejects(documentRead({get:async(...args)=>{const row=await stub.get(...args);if(i++)row.evidence.revision=token;return row}},"A.md"),/changed/);
});
test("attachment preserves requested range",()=>{
  const a=attachment({evidence:{path:"A.md",revision:token,start:1,end:4,total:4,text:"abc"}},"A.md",0,4000);
  assert.deepEqual(attachmentLocators([a]),[{path:"A.md",revision:token,offset:0,limit:4000}]);
  assert.throws(()=>attachmentLocators(Array(9).fill(a)));
});
test("tab recovery binds identity and stable body",()=>{
  const map=new Map(),storage={getItem:k=>map.get(k)??null,setItem:(k,v)=>map.set(k,v),removeItem:k=>map.delete(k)};
  const r=new Recovery(storage,"https://example.com");
  const write=command("POST","/v1/chat/send",{prompt:"private"},key);
  const record=r.prepare(stream,write);
  assert.deepEqual(new Recovery(storage,"https://example.com").read(),record);
  assert.throws(()=>r.prepare(key,write),/Resolve/);
  assert.throws(()=>new Recovery(storage,"https://other.example.com").read());
  r.clear(record);assert.equal(r.read(),null);
});
test("ambiguous writes survive later authorization failure",()=>{
  const w=new Writes(),cmd=command("POST","/v1/wander/start",{},key);
  w.prepare(cmd);assert.equal(w.begin(),cmd);w.failed(new Error("network"));
  assert.equal(w.begin(),cmd);w.failed(new Failure(401,"unauthorized"));assert.equal(w.pending,cmd);w.abandon();
  w.prepare(cmd);w.begin();w.failed(new Failure(409,"revision_conflict"));assert.equal(w.pending,null);
  w.prepare(cmd,true);w.begin();w.failed(new Failure(409,"revision_conflict"));assert.equal(w.pending,cmd);
});

test("visual snapshots, marker-only reuse, delta and expired frame",async()=>{
  let phase=1,geometry=0;const epoch=stream;
  const node={path:"A.md",title:"A",x:0,y:0,width:100,height:60};
  const client={get:async(route,q)=>{
    const generation=phase>=3?2:1;
    if(route==="/v1/telemetry"){
      if(phase===4&&q.epoch)throw new Failure(409,"visual_resnapshot_required");
      return {epoch,frame:phase,generation,markers:[[1,phase,0,0,"walk"]]};
    }
    geometry++;
    const items=q.part==="edges"?[]:route==="/v1/graph/delta"?[{op:"position",path:"A.md",x:20,y:0,width:100,height:60}]:[{...node,x:phase>=3?20:0}];
    return {epoch,frame:phase,from:q.from,to:q.to,generation,items,total:items.length,next_offset:null};
  }};
  const first=await graphUpdate(client);assert.equal(first.nodes.size,1);assert.equal(geometry,2);
  phase=2;const second=await graphUpdate(client,first);assert.equal(second.nodes,first.nodes);assert.equal(second.edges,first.edges);assert.equal(geometry,2);
  phase=3;const third=await graphUpdate(client,second);assert.equal(third.nodes.get("A.md").x,20);assert.equal(first.nodes.get("A.md").x,0);assert.equal(geometry,4);
  phase=4;const fourth=await graphUpdate(client,third);assert.equal(fourth.frame,4);assert.equal(geometry,6);
});
test("invalid geometry page does not install partial frame",async()=>{
  const c={get:async(route,q)=>route==="/v1/telemetry"?{epoch:stream,frame:1,generation:1,markers:[]}:{epoch:stream,frame:1,generation:1,total:1,items:[],next_offset:null}};
  await assert.rejects(graphUpdate(c),/Incomplete graph/);
});

test("authenticated revision and cache pinned WAV transfer",async()=>{
  const pcm=()=>{
  const a=new Uint8Array(48),v=new DataView(a.buffer);
  const tag=(at,s)=>a.set(new TextEncoder().encode(s),at);
  tag(0,"RIFF");v.setUint32(4,40,true);tag(8,"WAVE");tag(12,"fmt ");
  v.setUint32(16,16,true);v.setUint16(20,1,true);v.setUint16(22,1,true);
  v.setUint32(24,24000,true);v.setUint32(28,48000,true);v.setUint16(32,2,true);v.setUint16(34,16,true);
  tag(36,"data");v.setUint32(40,4,true);return a;
};
  const bytes=pcm();
  const c=new Oxygen("https://example.com",token,async(url,options)=>{
    if(url.pathname==="/v1/status")return reply({api_version:1});
    if(url.pathname==="/v1/events/cursor")return reply({stream,cursor:0});
    assert.equal(url.pathname,"/v1/speech/audio");assert.equal(options.headers["X-Oxygen-Stream"],stream);
    assert.equal(options.headers.Authorization,"Bearer "+token);assert.equal(options.headers.Accept,"audio/wav");
    assert.equal(url.searchParams.get("revision"),token);assert.equal(url.searchParams.get("cache_key"),"b".repeat(64));
    return new Response(bytes,{headers:{"Content-Type":"audio/wav"}});
  });
  await c.connect();const value=await c.audio({id:key,revision:token,cache_key:"b".repeat(64),ready:true});
  assert.deepEqual(new Uint8Array(value),bytes);c.close();
  await assert.rejects(boundedWav(new Response("not audio",{headers:{"Content-Type":"audio/wav"}})),/Invalid WAV/);
  await assert.rejects(boundedWav(new Response(bytes,{headers:{"Content-Type":"text/plain"}})),/Expected WAV/);
});
