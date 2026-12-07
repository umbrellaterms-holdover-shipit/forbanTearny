// Explicitly selected local projection; never fetches, starts work, or stores credentials.
// IndexedDB transactions atomically replace a bounded scope snapshot. No automatic eviction.
import {endpoint,ordinary,hash,noteCommand,MAX_EDIT} from "./oxygen.mjs";
const UUID=/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const DIGEST=/^[0-9a-f]{64}$/;
export const MAX_NOTES=128, MAX_BYTES=8*1024*1024;
const bytes=s=>new TextEncoder().encode(s).byteLength;
const exactKeys=(o,k)=>o&&typeof o==="object"&&!Array.isArray(o)&&Object.keys(o).length===k.length&&k.every(x=>Object.hasOwn(o,x));
export function selection(origin,vault,replica,stream){
  if(![vault,replica,stream].every(x=>typeof x==="string"&&UUID.test(x))||vault===replica)throw Error("Invalid verified replica");
  return Object.freeze({origin:endpoint(origin),vault,replica,stream});
}
const same=(a,b)=>JSON.stringify(a)===JSON.stringify(b);
const key=s=>JSON.stringify([s.origin,s.vault,s.replica,s.stream]);
const empty=s=>({version:1,scope:s,serial:0,notes:[]});
function bounded(state){
  if(state.notes.length>MAX_NOTES||bytes(JSON.stringify(state))>MAX_BYTES)throw Error("Offline storage limit reached; retain drafts and explicitly remove saved notes");
  return state;
}
function validText(text){return typeof text==="string"&&text.length<=MAX_EDIT;}
function checkedScope(s){
  if(!exactKeys(s,["origin","vault","replica","stream"]))throw Error("Invalid saved scope");
  const canonical=selection(s.origin,s.vault,s.replica,s.stream);
  if(!same(s,canonical))throw Error("Noncanonical saved scope");
  return canonical;
}
async function checked(state,scope){
  if(!exactKeys(state,["version","scope","serial","notes"])||state.version!==1||!same(checkedScope(state.scope),scope)||
      !Number.isSafeInteger(state.serial)||state.serial<0||!Array.isArray(state.notes))throw Error("Invalid or mismatched offline projection");
  bounded(state);const paths=new Set();
  for(const row of state.notes){
    if(!exactKeys(row,["path","revision","text","draft","pending"])||!ordinary(row.path)||paths.has(row.path)||
        !DIGEST.test(row.revision)||!validText(row.text)||await hash(row.text)!==row.revision||
        row.draft!==null&&!validText(row.draft))throw Error("Corrupt saved note");
    paths.add(row.path);
    if(row.pending!==null){
      const p=row.pending;
      if(!exactKeys(p,["method","route","id","body"])||!UUID.test(p.id)||row.draft===null||
          !same(p,noteCommand({path:row.path,revision:row.revision,complete:true},row.path,row.draft,p.id)))
        throw Error("Corrupt saved command");
    }
  }
  return state;
}
export class OfflineNotes{
  constructor(scope,storage){this.scope=checkedScope(scope);this.storage=storage;}
  async read(){
    const stored=await this.storage.read(key(this.scope));
    return stored===undefined?empty(this.scope):await checked(stored,this.scope);
  }
  async change(transform){
    const current=await this.read();
    const next=structuredClone(current);
    await transform(next);
    if(current.serial===Number.MAX_SAFE_INTEGER)throw Error("Offline revision counter exhausted");
    next.serial=current.serial+1;await checked(next,this.scope);
    await this.storage.compareAndSet(key(this.scope),current.serial,next);
    return next;
  }
  // Caller must obtain a complete verified document under an explicitly connected matching scope.
  async remember(verifiedScope,document){
    if(!same(checkedScope(verifiedScope),this.scope)||document.complete!==true||!ordinary(document.path)||
        !validText(document.text)||!DIGEST.test(document.revision)||await hash(document.text)!==document.revision)
      throw Error("Only a complete verified note from this selected replica can be saved");
    return this.change(state=>{
      const old=state.notes.find(x=>x.path===document.path);
      if(old&&(old.draft!==null||old.pending!==null))throw Error("Saved draft or command must be resolved before refreshing the note");
      const row={path:document.path,revision:document.revision,text:document.text,draft:null,pending:null};
      if(old)state.notes[state.notes.indexOf(old)]=row;else state.notes.push(row);
    });
  }
  async search(query=""){
    if(typeof query!=="string"||query.length>300)throw Error("Invalid search");
    const state=await this.read(),q=query.toLowerCase();
    return state.notes.filter(row=>row.path.toLowerCase().includes(q)||(row.draft??row.text).toLowerCase().includes(q))
      .map(row=>({path:row.path,revision:row.revision,text:row.draft??row.text,dirty:row.draft!==null,pending:row.pending!==null}));
  }
  async draft(path,expectedRevision,text,expectedDraft=undefined){
    if(!validText(text))throw Error("Offline draft exceeds note limit");
    return this.change(state=>{
      const row=find(state,path);
      if(row.revision!==expectedRevision||row.pending!==null||expectedDraft!==undefined&&row.draft!==expectedDraft)throw Error("Saved revision or draft changed, or command pending");
      row.draft=text===row.text?null:text;
    });
  }
  async prepare(path,expectedRevision,expectedDraft=undefined){
    let result;
    await this.change(state=>{
      const row=find(state,path);
      if(row.revision!==expectedRevision||row.draft===null||expectedDraft!==undefined&&row.draft!==expectedDraft)throw Error("No exact reviewed draft to submit");
      // Repeated explicit recovery returns the same key/body. Never dispatch here.
      result=row.pending??noteCommand({path,revision:row.revision,complete:true},path,row.draft);
      row.pending=result;
    });
    return result;
  }
  async rebase(verifiedScope,path,expectedRevision,expectedDraft,document,merged){
    if(!same(checkedScope(verifiedScope),this.scope)||document.path!==path||document.complete!==true||
        !validText(document.text)||!DIGEST.test(document.revision)||await hash(document.text)!==document.revision||!validText(merged))
      throw Error("Invalid reviewed server revision or merged draft");
    return this.change(state=>{
      const row=find(state,path);
      if(row.revision!==expectedRevision||row.draft!==expectedDraft||row.pending!==null||row.draft===null)
        throw Error("Draft changed or submitted command remains unresolved");
      row.text=document.text;row.revision=document.revision;row.draft=merged===document.text?null:merged;
    });
  }
  async confirm(verifiedScope,write,receipt){
    if(!same(checkedScope(verifiedScope),this.scope))throw Error("Receipt belongs to another replica");
    return this.change(async state=>{
      const row=state.notes.find(x=>same(x.pending,write));
      if(!row||receipt?.path!==row.path||receipt.revision!==await hash(row.draft))throw Error("Unexpected offline save receipt");
      row.text=row.draft;row.revision=receipt.revision;row.draft=null;row.pending=null;
    });
  }
  // Abandoning an unconfirmed command does not cancel remote work; retain draft/base.
  async abandon(path,expectedWrite){
    return this.change(state=>{
      const row=find(state,path);
      if(row.pending===null||!same(row.pending,expectedWrite))throw Error("Pending command changed");
      row.pending=null;
    });
  }
  async removeEmptyScope(){
    const current=await this.read();
    if(current.notes.length!==0)throw Error("Remove clean saved notes individually; drafts must be resolved first");
    await this.storage.deleteEmpty(key(this.scope),current.serial);
  }
  async removeClean(path){
    return this.change(state=>{
      const row=find(state,path);
      if(row.draft!==null||row.pending!==null)throw Error("Cannot silently discard an offline draft or submitted command");
      state.notes.splice(state.notes.indexOf(row),1);
    });
  }
}
function find(state,path){
  const row=state.notes.find(x=>x.path===path);
  if(!row)throw Error("Note is not saved for offline access");return row;
}
const DB="oxygen-offline-notes-v1", STORE="projection";
export async function openOfflineStorage(factory=globalThis.indexedDB){
  if(!factory)throw Error("IndexedDB unavailable; offline persistence disabled");
  const db=await new Promise((resolve,reject)=>{
    const request=factory.open(DB,1);let rejected=false;
    request.onupgradeneeded=()=>request.result.createObjectStore(STORE);
    request.onerror=()=>reject(request.error??Error("Offline storage unavailable"));
    request.onblocked=()=>{rejected=true;reject(Error("Offline storage blocked by another tab"));};
    request.onsuccess=()=>{if(rejected)request.result.close();else resolve(request.result);};
  });
  db.onversionchange=()=>db.close();
  return {
    close:()=>db.close(),
    scopes(origin){return new Promise((resolve,reject)=>{
      const tx=db.transaction(STORE,"readonly"),req=tx.objectStore(STORE).getAllKeys(undefined,5);
      tx.oncomplete=()=>{try{
        if(req.result.length>4)throw Error("Offline scope inventory exceeds limit");
        const scopes=req.result.map(raw=>{
          if(typeof raw!=="string"||raw.length>4096)throw Error("Invalid stored scope key");
          const parts=JSON.parse(raw);if(!Array.isArray(parts)||parts.length!==4)throw Error("Invalid stored scope key");
          const scope=selection(...parts);if(key(scope)!==raw||scope.origin!==endpoint(origin))throw Error("Offline scope is not bound to this origin");
          return scope;
        });resolve(scopes);
      }catch(e){reject(e);}};
      tx.onabort=tx.onerror=()=>reject(tx.error??Error("Offline scope listing failed"));
    });},
    read(k){return new Promise((resolve,reject)=>{
      const tx=db.transaction(STORE,"readonly"),req=tx.objectStore(STORE).get(k);
      tx.oncomplete=()=>resolve(req.result);
      tx.onabort=tx.onerror=()=>reject(tx.error??Error("Offline storage read failed"));
    });},
    deleteEmpty(k,serial){return new Promise((resolve,reject)=>{
      const tx=db.transaction(STORE,"readwrite"),store=tx.objectStore(STORE),req=store.get(k);let failure=null;
      req.onsuccess=()=>{
        if(req.result===undefined)return;
        if(req.result?.serial!==serial||!Array.isArray(req.result.notes)||req.result.notes.length!==0){
          failure=Error("Saved scope changed or is not empty");tx.abort();return;
        }
        store.delete(k);
      };
      tx.oncomplete=()=>resolve();tx.onabort=tx.onerror=()=>reject(failure??tx.error??Error("Could not remove empty saved scope"));
    });},
    compareAndSet(k,serial,next){return new Promise((resolve,reject)=>{
      const tx=db.transaction(STORE,"readwrite"),store=tx.objectStore(STORE),req=store.get(k);
      let failure=null;
      req.onsuccess=()=>{
        if((req.result===undefined?0:req.result?.serial)!==serial){
          failure=Error("Offline projection changed in another tab; reload and review");tx.abort();return;
        }
        // Bound total retained scopes, not merely each scope. Refuse rather than evict.
        const count=store.count();
        count.onsuccess=()=>{
          if(req.result===undefined&&count.result>=4){failure=Error("Offline scope limit reached; explicit removal required");tx.abort();return;}
          store.put(next,k);
        };
      };
      tx.oncomplete=()=>resolve();
      tx.onabort=tx.onerror=()=>reject(failure??tx.error??Error("Offline storage write failed; draft not confirmed"));
    });}
  };
}
