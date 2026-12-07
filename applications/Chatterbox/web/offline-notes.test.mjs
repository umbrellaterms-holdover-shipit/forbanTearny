import test from "node:test";
import assert from "node:assert/strict";
import {webcrypto} from "node:crypto";
import {OfflineNotes,selection,openOfflineStorage,MAX_NOTES} from "./offline-notes.mjs";
import {hash} from "./oxygen.mjs";
import {staticPath,FILES} from "./offline-shell.mjs";
if(!globalThis.crypto)globalThis.crypto=webcrypto;
const ids=["00000000-0000-0000-0000-000000000001","00000000-0000-0000-0000-000000000002","00000000-0000-0000-0000-000000000003"];
const scope=selection("https://example.com",...ids);
const other=selection("https://example.com",ids[0],ids[1],"00000000-0000-0000-0000-000000000004");
class Memory{
  rows=new Map();fail=false;
  async read(k){return structuredClone(this.rows.get(k));}
  async deleteEmpty(k,serial){const current=this.rows.get(k);if(current&&(current.serial!==serial||current.notes.length))throw Error("Scope changed");this.rows.delete(k);}
  async compareAndSet(k,serial,next){
    if(this.fail)throw Error("Quota exceeded");
    if((this.rows.get(k)?.serial??0)!==serial)throw Error("CAS mismatch");
    this.rows.set(k,structuredClone(next));
  }
}
const doc=async(path,text)=>({path,text,revision:await hash(text),complete:true});
test("explicit scope, verified complete note, local search and isolated restart",async()=>{
  const memory=new Memory(),a=new OfflineNotes(scope,memory),d=await doc("A.md","first seed");
  await assert.rejects(a.remember(other,d));await assert.rejects(a.remember(scope,{...d,text:"changed"}));
  await assert.rejects(a.remember(scope,{...d,path:"Chats/a.md"}));
  await a.remember(scope,d);
  assert.equal((await new OfflineNotes(scope,memory).search("seed")).length,1);
  assert.equal((await new OfflineNotes(other,memory).search()).length,0);
  assert.throws(()=>selection("https://a:secret@example.com",...ids));
});
test("immutable pending command survives restart and mismatched receipts",async()=>{
  const memory=new Memory(),a=new OfflineNotes(scope,memory),d=await doc("A.md","base");
  await a.remember(scope,d);await a.draft(d.path,d.revision,"draft");
  const write=await a.prepare(d.path,d.revision),b=new OfflineNotes(scope,memory);
  assert.deepEqual(await b.prepare(d.path,d.revision),write);
  assert.equal(JSON.parse(write.body).revision,d.revision);
  await assert.rejects(b.draft(d.path,d.revision,"different"));
  await assert.rejects(b.remember(scope,await doc(d.path,"new server")));
  await assert.rejects(b.confirm(other,write,{path:d.path,revision:await hash("draft")}));
  await assert.rejects(b.confirm(scope,write,{path:d.path,revision:d.revision}));
  await assert.rejects(b.removeClean(d.path));
  await b.confirm(scope,write,{path:d.path,revision:await hash("draft")});
  const [row]=await b.search();assert.equal(row.text,"draft");assert.equal(row.pending,false);assert.equal(row.dirty,false);
});
test("quota and stale cross-tab write never acknowledge a draft; explicit abandonment preserves text",async()=>{
  const memory=new Memory(),a=new OfflineNotes(scope,memory),d=await doc("A.md","base");
  await a.remember(scope,d);memory.fail=true;
  await assert.rejects(a.draft(d.path,d.revision,"draft"));assert.equal((await a.search())[0].text,"base");
  memory.fail=false;await a.draft(d.path,d.revision,"draft");
  const write=await a.prepare(d.path,d.revision);await a.abandon(d.path,write);
  assert.equal((await a.search())[0].dirty,true);assert.equal((await a.search())[0].pending,false);
  const results=await Promise.allSettled([a.draft(d.path,d.revision,"one"),a.draft(d.path,d.revision,"two")]);
  assert.equal(results.filter(x=>x.status==="fulfilled").length,1);
});
test("stale editor and explicit conflict rebase preserve reviewed draft",async()=>{
  const memory=new Memory(),a=new OfflineNotes(scope,memory),d=await doc("A.md","base");
  await a.remember(scope,d);await a.draft(d.path,d.revision,"one",null);
  await assert.rejects(a.draft(d.path,d.revision,"two",null));
  await assert.rejects(a.prepare(d.path,d.revision,"two"));
  const next=await doc(d.path,"remote");
  await assert.rejects(a.rebase(other,d.path,d.revision,"one",next,"merged"));
  const write=await a.prepare(d.path,d.revision,"one");
  await assert.rejects(a.rebase(scope,d.path,d.revision,"one",next,"merged"));
  await a.abandon(d.path,write);
  await assert.rejects(a.rebase(scope,d.path,d.revision,"two",next,"merged"));
  await a.rebase(scope,d.path,d.revision,"one",next,"merged");
  const [row]=await a.search();assert.equal(row.revision,next.revision);assert.equal(row.text,"merged");
  assert.equal(JSON.parse((await a.prepare(d.path,next.revision,"merged")).body).revision,next.revision);
});
test("corrupt stored data and unavailable database fail closed",async()=>{
  const memory=new Memory(),a=new OfflineNotes(scope,memory),d=await doc("A.md","base");
  await a.remember(scope,d);for(const row of memory.rows.values())row.notes[0].text="damaged";
  await assert.rejects(a.search());await assert.rejects(openOfflineStorage(null));
});
test("projection count is bounded without automatic eviction",async()=>{
  const memory=new Memory(),a=new OfflineNotes(scope,memory);
  for(let i=0;i<MAX_NOTES;i++)await a.remember(scope,await doc("Note"+i+".md",""));
  await assert.rejects(a.remember(scope,await doc("Overflow.md","")));
  assert.equal((await a.search()).length,MAX_NOTES);
});

test("empty scope deletion never discards a draft",async()=>{
  const memory=new Memory(),a=new OfflineNotes(scope,memory),d=await doc("A.md","base");
  await a.remember(scope,d);await assert.rejects(a.removeEmptyScope());
  await a.draft(d.path,d.revision,"draft");await assert.rejects(a.removeClean(d.path));
  await a.draft(d.path,d.revision,d.text,"draft");await a.removeClean(d.path);
  await a.removeEmptyScope();assert.equal(memory.rows.size,0);
});
test("offline shell intercepts only exact unauthenticated static GET paths",()=>{
  const origin="https://example.com";
  for(const path of Object.keys(FILES))assert.equal(staticPath(new Request(origin+path),origin),path);
  for(const path of ["/v1/notes","/ui/?token=secret","/ui/app.mjs?v=1","/ui/unknown","/ui/offline-notes.test.mjs"])
    assert.equal(staticPath(new Request(origin+path),origin),null);
  assert.equal(staticPath(new Request(origin+"/ui/app.mjs",{headers:{Authorization:"Bearer secret"}}),origin),null);
  assert.equal(staticPath(new Request(origin+"/ui/app.mjs",{method:"POST"}),origin),null);
  assert.equal(staticPath(new Request("https://other.example/ui/app.mjs"),origin),null);
});
