// Pure browser contract. No storage, third-party dependencies or provider secrets.
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const routeOK = r => /^\/v1\/[a-z0-9-]+(?:\/[a-z0-9-]+)*$/.test(r);
const MAX = 8 * 1024 * 1024;
export class Failure extends Error {
  constructor(status, code) { super("Oxygen HTTP " + status + " (" + code + ")"); this.status = status; this.code = code; }
}
export function endpoint(value) {
  const u = new URL(value);
  if (!(u.protocol === "https:" || u.protocol === "http:" && ["localhost","127.0.0.1","[::1]"].includes(u.hostname)) ||
      u.username || u.password || u.search || u.hash || u.pathname !== "/") throw new Error("Use a trusted HTTPS origin or local loopback.");
  return u.origin;
}
export function command(method, route, data, id = globalThis.crypto.randomUUID()) {
  if (!["POST","PUT"].includes(method) || !routeOK(route) || !UUID.test(id)) throw new Error("Invalid command");
  const body = JSON.stringify(data);
  if (typeof body !== "string" || new TextEncoder().encode(body).length > 2 * 1024 * 1024) throw new Error("Request too large");
  return Object.freeze({method,route,id,body});
}
async function bounded(response,max=MAX) {
  if (!response.body) throw new Failure(response.status,"invalid_response");
  const reader = response.body.getReader();
  const decoder = new TextDecoder("utf-8",{fatal:true});
  let count=0, text="";
  try {
    for (;;) {
      const {value,done}=await reader.read();
      if(done) break;
      count+=value.byteLength;
      if(count>max) throw new Error("Response exceeds client limit");
      text+=decoder.decode(value,{stream:true});
    }
    text+=decoder.decode();
    const row=JSON.parse(text);
    if(!row || typeof row!=="object" || Array.isArray(row)) throw new Error("Invalid object");
    return row;
  } catch(error) {
    await reader.cancel().catch(()=>{});
    if(count>max) throw error;
    throw new Failure(response.status,"invalid_response");
  } finally {reader.releaseLock();}
}
const seq = x => Number.isSafeInteger(x) && x>=0;
export class Oxygen {
  #origin; #key; #fetch; #stream=null; #closed=false; #active=new Set();
  constructor(origin,key,transport=globalThis.fetch.bind(globalThis)){
    this.#origin=endpoint(origin);
    if(!/^[0-9a-f]{64}$/.test(key)) throw new Error("Enter a 64-character Oxygen API key.");
    this.#key=key;this.#fetch=transport;
  }
  async #request(route,query={},write=null,audio=null){
    if(this.#closed) throw new Error("Disconnected");
    if(!routeOK(route)) throw new Error("Invalid API route");
    const url=new URL(route,this.#origin);
    for(const [key,value] of Object.entries(query)) url.searchParams.set(key,String(value));
    const headers={Authorization:"Bearer "+this.#key,Accept:audio?"audio/wav":"application/json"};
    if(this.#stream) headers["X-Oxygen-Stream"]=this.#stream;
    if(write){headers["Idempotency-Key"]=write.id;headers["Content-Type"]="application/json";}
    const abort=new AbortController();this.#active.add(abort);
    const timer=setTimeout(()=>abort.abort(),25000);
    try{
      const response=await this.#fetch(url,{method:write?.method??"GET",headers,body:write?.body,signal:abort.signal,redirect:"error",cache:"no-store",credentials:"omit",mode:"same-origin",referrerPolicy:"no-referrer"});
      if(audio&&response.ok)return await boundedWav(response,audio.maxBytes,audio.expectedBytes,audio.maxDecodedBytes);
      const row=await bounded(response,audio?Math.min(MAX,audio.maxBytes):MAX);
      if(!response.ok){const code=row.error?.code;throw new Failure(response.status,typeof code==="string"&&/^[a-z0-9_]{1,80}$/.test(code)?code:"http_error");}
      return row;
    }finally{clearTimeout(timer);this.#active.delete(abort);}
  }
  get(route,query={}){return this.#request(route,query);}
  // Explicit callers must supply a reviewed byte allowance and exact metadata size.
  // The one-argument legacy path retains the old transport ceiling, but validates PCM too.
  audio(meta,maxBytes,maxDecodedBytes=MAX_DECODED_AUDIO){
    const explicit=maxBytes!==undefined;
    if(!this.#stream||meta?.ready!==true||!UUID.test(meta.id)||!/^[0-9a-f]{64}$/.test(meta.revision)||!/^[0-9a-f]{64}$/.test(meta.cache_key))
      throw new Error("Refresh ready audio metadata first");
    const allowance=audioLimit(explicit?maxBytes:MAX_WAV_BYTES);
    const expected=meta.bytes===undefined&&!explicit?null:audioLimit(meta.bytes);
    if(expected!==null&&expected>allowance)throw new Error("Audio exceeds reviewed transfer allowance");
    decodeLimit(maxDecodedBytes);
    return this.#request("/v1/speech/audio",{id:meta.id,revision:meta.revision,cache_key:meta.cache_key},null,
      {maxBytes:expected??allowance,expectedBytes:expected,maxDecodedBytes});
  }
  send(write){
    if(!this.#stream) throw new Error("Connect to a vault before writing");
    if(!["POST","PUT"].includes(write.method)||!UUID.test(write.id)||typeof write.body!=="string"||new TextEncoder().encode(write.body).length>2*1024*1024) throw new Error("Invalid command");
    return this.#request(write.route,{},write);
  }
  async connect(){
    const status=await this.get("/v1/status");if(status.api_version!==1) throw new Error("Unsupported API version");
    const cursor=await this.cursor();return {status,cursor};
  }
  async cursor(){
    const row=await this.get("/v1/events/cursor");
    if(!UUID.test(row.stream)||!seq(row.cursor)) throw new Error("Invalid event cursor");
    if(this.#stream&&this.#stream!==row.stream) throw new Failure(409,"vault_identity_changed");
    this.#stream=row.stream;return Object.freeze({stream:row.stream,sequence:row.cursor});
  }
  async events(previous){
    const row=await this.get("/v1/events",{stream:previous.stream,after:previous.sequence,limit:100});
    let next=previous.sequence;
    if(row.stream!==previous.stream||!Array.isArray(row.events)) throw new Error("Event stream changed");
    for(const event of row.events)if(event.stream!==previous.stream||event.sequence!==++next||!seq(next)) throw new Error("Discontinuous event sequence");
    if(row.cursor!==next) throw new Error("Invalid event cursor");
    return {cursor:Object.freeze({stream:row.stream,sequence:next}),events:row.events,more:row.more===true};
  }
  close(){this.#closed=true;this.#key="";for(const abort of this.#active)abort.abort();this.#active.clear();}
}
export function passage(row,path,offset,revision=""){
  const e=row.evidence;
  if(!e||e.path!==path||!(/^[0-9a-f]{64}$/).test(e.revision)||!seq(e.start)||!seq(e.end)||!seq(e.total)||
      e.start!==offset||e.end<e.start||e.end>e.total||typeof e.text!=="string"||e.end-e.start!==e.text.length||
      e.start===e.end&&e.end<e.total||revision&&revision!==e.revision) throw new Error("Invalid or changed note passage; reopen the note");
  return e;
}

export const MAX_EDIT=250000;
export async function hash(text){
  const bytes=await globalThis.crypto.subtle.digest("SHA-256",new TextEncoder().encode(text));
  return Array.from(new Uint8Array(bytes),b=>b.toString(16).padStart(2,"0")).join("");
}
export function ordinary(path){
  return typeof path==="string"&&path.length<=1024&&/\.md$/i.test(path)&&
    !/^(chats|prompts)\//i.test(path)&&!path.split("/").some(p=>!p.trim()||p.startsWith(".")||/[\\<>:"|?*\u0000-\u001f]/.test(p)||/[. ]$/.test(p));
}
export async function documentRead(client,path){
  let text="",offset=0,total=-1,revision="";
  do{
    const e=passage(await client.get("/v1/note",{path,offset,limit:32000}),path,offset,revision);
    if(total===-1){total=e.total;revision=e.revision;if(total>MAX_EDIT)return {path,revision,total,complete:false};}
    if(e.total!==total||e.text.length>32000)throw new Error("Note changed while loading");
    text+=e.text;offset=e.end;
  }while(offset<total);
  if(await hash(text)!==revision)throw new Error("Note revision mismatch");
  return {path,revision,text,total,complete:true};
}
export function noteCommand(base,path,text,id){
  if(!ordinary(path)||!base.complete||typeof text!=="string"||text.length>MAX_EDIT||
      base.revision!=="missing"&&(!ordinary(base.path)||base.path!==path||!/^[0-9a-f]{64}$/.test(base.revision)))throw new Error("Only complete ordinary notes can be saved");
  return command("PUT","/v1/note",{path,revision:base.revision,text},id);
}
export function attachment(row,path,offset,limit){
  const e=row.evidence;
  if(!Number.isSafeInteger(offset)||offset<0||!Number.isSafeInteger(limit)||limit<1||limit>18000||!e||
     !Number.isSafeInteger(e.start)||e.start<offset||e.start-offset>1)throw new Error("Invalid attachment range");
  passage(row,path,e.start);
  if(!e.text.length||e.text.length>limit)throw new Error("Empty or oversized attachment");
  return Object.freeze({path,revision:e.revision,offset,limit,length:e.text.length,preview:e.text});
}
export function attachmentLocators(items){
  if(items.length>8||items.reduce((n,a)=>n+a.length,0)>32000)throw new Error("Maximum 8 attachments and 32000 characters");
  return items.map(({path,revision,offset,limit})=>({path,revision,offset,limit}));
}
export const RECOVERY_KEY="oxygen.pending.v1";
export class Recovery{
  constructor(storage,origin){this.storage=storage;this.origin=endpoint(origin);}
  read(){
    const raw=this.storage.getItem(RECOVERY_KEY);if(raw===null)return null;
    if(raw.length>5*1024*1024)throw new Error("Recovery record too large");
    const r=JSON.parse(raw),c=r?.write;
    if(r?.version!==1||r.origin!==this.origin||!UUID.test(r.stream)||!c||!["POST","PUT"].includes(c.method)||
      !routeOK(c.route)||!UUID.test(c.id)||typeof c.body!=="string"||new TextEncoder().encode(c.body).length>2*1024*1024)throw new Error("Invalid recovery record");
    return Object.freeze({version:1,origin:r.origin,stream:r.stream,write:Object.freeze({method:c.method,route:c.route,id:c.id,body:c.body})});
  }
  prepare(stream,write){
    if(!UUID.test(stream))throw new Error("Invalid vault stream");
    const record={version:1,origin:this.origin,stream,write},prior=this.read();
    if(prior&&JSON.stringify(prior)!==JSON.stringify(record))throw new Error("Resolve existing submitted command first");
    this.storage.setItem(RECOVERY_KEY,JSON.stringify(record));
    if(JSON.stringify(this.read())!==JSON.stringify(record))throw new Error("Could not confirm recovery record");
    return record;
  }
  clear(record){
    const prior=this.read();if(!prior)return;
    if(JSON.stringify(prior)!==JSON.stringify(record))throw new Error("Recovery identity mismatch");
    this.discard();
  }
  discard(){
    this.storage.removeItem(RECOVERY_KEY);
    if(this.storage.getItem(RECOVERY_KEY)!==null)throw new Error("Could not clear recovery record");
  }
}
export class Writes {
  pending=null;busy=false;uncertain=false;
  prepare(write,recovered=false){
    if(this.pending||this.busy)throw new Error("Resolve previous command first");
    this.pending=write;this.uncertain=recovered;
  }
  begin(){if(!this.pending||this.busy)throw new Error("No command to send");this.busy=true;return this.pending;}
  definite(error){return !this.uncertain&&error instanceof Failure&&error.status>=400&&error.status<500&&
      ["revision_conflict","mutation_conflict","managed_note","invalid_request","not_found","paused","conflict","unauthorized"].includes(error.code);}
  failed(error){this.busy=false;if(this.definite(error))this.pending=null;else this.uncertain=true;}
  accepted(){this.busy=false;this.pending=null;this.uncertain=false;}
  abandon(){if(this.busy)throw new Error("Command in progress");this.accepted();}
}

const coordinates=(r,keys)=>{if(!keys.every(k=>Number.isFinite(r[k])))throw new Error("Invalid graph coordinate");return r};
const graphNode=r=>{if(!r||typeof r.path!=="string"||!r.path)throw new Error("Invalid node");return Object.freeze({...coordinates(r,["x","y","width","height"])});};
const edgeKey=k=>{if(!Array.isArray(k)||k.length!==3||typeof k[0]!=="string"||typeof k[1]!=="string"||!seq(k[2]))throw new Error("Invalid edge key");return JSON.stringify(k);};
const graphEdge=r=>{edgeKey(r.key);return Object.freeze({...coordinates(r,["sx","sy","tx","ty"])});};
async function graphPages(c,t,prior,part){
  const items=[];let offset=0,total=null;const delta=prior!==null;
  for(;;){
    const q={epoch:t.epoch,part,offset,limit:200};
    if(delta){q.from=prior.frame;q.to=t.frame;}else q.frame=t.frame;
    const row=await c.get(delta?"/v1/graph/delta":"/v1/graph/frame",q);
    if(row.epoch!==t.epoch||row.generation!==t.generation||(delta?(row.from!==prior.frame||row.to!==t.frame):row.frame!==t.frame)||
        !seq(row.total)||row.total>100000||total!==null&&row.total!==total||!Array.isArray(row.items)||row.items.length>200)throw new Error("Invalid or oversized graph page");
    total=row.total;items.push(...row.items);
    if(items.length>total)throw new Error("Graph page overflow");
    if(row.next_offset===null){if(items.length!==total)throw new Error("Incomplete graph");return items;}
    if(row.next_offset!==items.length||items.length<=offset)throw new Error("Invalid graph cursor");
    offset=items.length;
  }
}
async function visual(c,previous){
  const t=await c.get("/v1/telemetry",previous?{epoch:previous.epoch,after:previous.frame}:{});
  if(!UUID.test(t.epoch)||!seq(t.frame)||!seq(t.generation)||previous&&(t.epoch!==previous.epoch||t.frame<previous.frame||t.generation<previous.generation))throw new Error("Invalid visual identity");
  if(t.unchanged){if(!previous||t.frame!==previous.frame||t.generation!==previous.generation)throw new Error("Invalid unchanged frame");return previous;}
  if(previous&&t.frame===previous.frame||!Array.isArray(t.markers)||t.markers.length>1111)throw new Error("Invalid visual frame");
  for(const m of t.markers)if(!Array.isArray(m)||m.length!==5||!seq(m[0])||!m.slice(1,4).every(Number.isFinite)||typeof m[4]!=="string")throw new Error("Invalid ant marker");
  let nodes=previous?.nodes,edges=previous?.edges;
  if(!previous||previous.generation!==t.generation){
    const ns=await graphPages(c,t,previous,"nodes"),es=await graphPages(c,t,previous,"edges");
    const n=new Map(previous?.nodes),e=new Map(previous?.edges);
    if(!previous){
      for(const raw of ns){const row=graphNode(raw);if(n.has(row.path))throw new Error("Duplicate node");n.set(row.path,row);}
      for(const raw of es){const row=graphEdge(raw),key=edgeKey(row.key);if(e.has(key))throw new Error("Duplicate edge");e.set(key,row);}
    }else{
      for(const row of ns){
        if(row.op==="remove"){if(!n.delete(row.path))throw new Error("Unknown removed node");}
        else if(row.op==="position"){const before=n.get(row.path);if(!before)throw new Error("Unknown moved node");n.set(row.path,graphNode({...before,...coordinates(row,["x","y","width","height"])}));}
        else if(row.op==="upsert"){const v=graphNode(row.node);n.set(v.path,v);}
        else throw new Error("Unknown node delta");
      }
      for(const row of es){
        if(row.op==="remove"){if(!e.delete(edgeKey(row.key)))throw new Error("Unknown removed edge");}
        else if(row.op==="upsert"){const v=graphEdge(row.edge);e.set(edgeKey(v.key),v);}
        else throw new Error("Unknown edge delta");
      }
    }
    nodes=n;edges=e;
  }
  return Object.freeze({epoch:t.epoch,frame:t.frame,generation:t.generation,nodes,edges,markers:t.markers,telemetry:t});
}
export async function graphUpdate(client,previous=null){
  try{return await visual(client,previous);}
  catch(e){if(previous&&e instanceof Failure&&e.code==="visual_resnapshot_required")return visual(client,null);throw e;}
}

export const MAX_WAV_BYTES=16*1024*1024;
export const MAX_DECODED_AUDIO=128*1024*1024;
const audioLimit=n=>{
  if(!Number.isSafeInteger(n)||n<44||n>MAX_WAV_BYTES)throw new Error("Invalid audio byte allowance");
  return n;
};
const decodeLimit=n=>{
  if(!Number.isSafeInteger(n)||n<1||n>MAX_DECODED_AUDIO)throw new Error("Invalid decoded audio allowance");
  return n;
};
// Strict PCM16 RIFF parser, matching the portable VoiceArtifact format.
// Bound decoded Float32 samples at a conservative 192 kHz output rate, plus
// source bytes and native-rate Float32 samples. Not a measured browser heap ceiling.
export function inspectWav(buffer,maxDecodedBytes=MAX_DECODED_AUDIO){
  decodeLimit(maxDecodedBytes);
  if(!(buffer instanceof ArrayBuffer)||buffer.byteLength<44||buffer.byteLength>MAX_WAV_BYTES)throw new Error("Invalid WAV length");
  const bytes=new Uint8Array(buffer),v=new DataView(buffer),size=bytes.length;
  const tag=(at,t)=>[...t].every((c,i)=>bytes[at+i]===c.charCodeAt(0));
  const u16=at=>v.getUint16(at,true),u32=at=>v.getUint32(at,true);
  if(!tag(0,"RIFF")||!tag(8,"WAVE")||u32(4)!==size-8)throw new Error("Invalid WAV header");
  let channels=0,rate=0,alignment=0,dataLength=-1;
  for(let at=12;at<size;){
    if(at+8>size)throw new Error("Invalid WAV chunk header");
    const length=u32(at+4),p=at+8,end=p+length,next=end+(length&1);
    if(end>size||next>size)throw new Error("Invalid WAV chunk length");
    if(tag(at,"fmt ")){
      if(channels||length<16||u16(p)!==1||u16(p+14)!==16)throw new Error("Only PCM16 WAV supported");
      channels=u16(p+2);rate=u32(p+4);alignment=u16(p+12);
      if(channels<1||channels>32||rate<8000||rate>192000||alignment!==channels*2||u32(p+8)!==rate*alignment)
        throw new Error("Invalid WAV format");
    }else if(tag(at,"data")){
      if(dataLength!==-1)throw new Error("Duplicate WAV data");
      dataLength=length;
    }
    at=next;
  }
  if(!channels||dataLength<=0||dataLength%alignment!==0)throw new Error("Invalid WAV data");
  const frames=dataLength/alignment,decodedFrames=Math.ceil(frames*192000/rate);
  const decodedBytes=decodedFrames*channels*4,estimatedBytes=size+frames*channels*4+decodedBytes;
  if(estimatedBytes>maxDecodedBytes)throw new Error("Audio decoding exceeds reviewed memory allowance");
  return Object.freeze({channels,rate,frames,decodedBytes,estimatedBytes});
}
export async function boundedWav(response,maxBytes=MAX_WAV_BYTES,expectedBytes=null,maxDecodedBytes=MAX_DECODED_AUDIO){
  audioLimit(maxBytes);decodeLimit(maxDecodedBytes);
  if(expectedBytes!==null&&audioLimit(expectedBytes)>maxBytes)throw new Error("Audio exceeds reviewed transfer allowance");
  const limit=expectedBytes??maxBytes;
  const reject=async message=>{
    if(response.body)await response.body.cancel().catch(()=>{});
    throw new Error(message);
  };
  if(!/^audio\/wav(?:;|$)/i.test(response.headers.get("content-type")??"")||!response.body)
    return reject("Expected WAV audio");
  const encoding=response.headers.get("content-encoding");
  if(encoding&&encoding.toLowerCase()!=="identity")return reject("Unsupported audio content encoding");
  const length=response.headers.get("content-length");
  if(length!==null&&(!/^\d+$/.test(length)||!Number.isSafeInteger(Number(length))||Number(length)>limit||
      expectedBytes!==null&&Number(length)!==expectedBytes))return reject("Audio length does not match reviewed allowance");
  const reader=response.body.getReader();
  // Fixed allocation; no unbounded array of chunks, no copy of an oversized chunk.
  const bytes=new Uint8Array(limit);let size=0;
  try{
    for(;;){
      const {value,done}=await reader.read();if(done)break;
      if(value.byteLength>limit-size)throw new Error("Audio exceeds transfer limit");
      bytes.set(value,size);size+=value.byteLength;
    }
    if(expectedBytes!==null&&size!==expectedBytes)throw new Error("Audio length does not match reviewed metadata");
    const buffer=size===limit?bytes.buffer:bytes.buffer.slice(0,size);
    inspectWav(buffer,maxDecodedBytes);return buffer;
  }catch(e){await reader.cancel().catch(()=>{});throw e;}finally{reader.releaseLock();}
}
