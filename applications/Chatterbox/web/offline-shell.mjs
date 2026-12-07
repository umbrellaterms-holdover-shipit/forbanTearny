// Opt-in static shell cache. No authenticated requests, dynamic responses or background sync.
export const CACHE="oxygen-ui-shell-v1";
export const FILES=Object.freeze({
  "/ui/":"text/html",
  "/ui/style.css":"text/css",
  "/ui/app.mjs":"text/javascript",
  "/ui/oxygen.mjs":"text/javascript",
  "/ui/offline-notes.mjs":"text/javascript",
  "/ui/audio-placement.mjs":"text/javascript"
});
const MARK="/ui/__offline-shell-ready-v1";
export function staticPath(request,origin){
  const u=new URL(request.url);
  if(request.method!=="GET"||u.origin!==origin||u.search||u.hash||
      request.headers.has("Authorization")||!Object.hasOwn(FILES,u.pathname))return null;
  return u.pathname;
}
async function bounded(response){
  const reader=response.body?.getReader();
  if(!reader)throw Error("Missing static body");
  const parts=[];let size=0;
  try{
    for(;;){const {done,value}=await reader.read();if(done)break;
      size+=value.byteLength;if(size>1024*1024)throw Error("Static asset exceeds limit");parts.push(value);}
    return new Blob(parts);
  }catch(e){await reader.cancel().catch(()=>{});throw e;}finally{reader.releaseLock();}
}
export async function ready(cache,origin){
  if(!(await cache.match(origin+MARK)))return false;
  for(const path of Object.keys(FILES))if(!(await cache.match(origin+path)))return false;
  return true;
}
export async function prime(storage,fetcher,origin){
  const cache=await storage.open(CACHE);
  if(await ready(cache,origin))return;
  // No response is served from an incomplete generation. Never replace a ready generation.
  await cache.delete(origin+MARK);
  try{
    for(const [path,mime] of Object.entries(FILES)){
      const url=origin+path,abort=new AbortController(),timer=setTimeout(()=>abort.abort(),15000);
      try{
        const response=await fetcher(url,{method:"GET",credentials:"omit",redirect:"error",cache:"no-store",
          mode:"same-origin",referrerPolicy:"no-referrer",signal:abort.signal});
        const h=response.headers;
        if(response.status!==200||response.url!==url||response.redirected||response.type!=="basic"||
            h.get("Content-Type")?.split(";")[0].trim().toLowerCase()!==mime||
            h.get("Cache-Control")!=="no-store"||h.get("X-Content-Type-Options")!=="nosniff"||
            !h.get("Content-Security-Policy")?.includes("frame-ancestors 'none'"))
          throw Error("Unexpected static asset response");
        const body=await bounded(response),headers=new Headers(h);
        headers.delete("Content-Encoding");headers.delete("Content-Length");
        await cache.put(url,new Response(body,{status:200,headers}));
      }finally{clearTimeout(timer);}
    }
    await cache.put(origin+MARK,new Response("ready-v1"));
    if(!await ready(cache,origin))throw Error("Incomplete static cache");
  }catch(e){await storage.delete(CACHE);throw e;}
}
export async function cached(storage,request,origin){
  const path=staticPath(request,origin);
  if(!path||!await storage.has(CACHE))return null;
  const cache=await storage.open(CACHE);
  return await ready(cache,origin)?await cache.match(origin+path)??null:null;
}
if(typeof ServiceWorkerGlobalScope!=="undefined"&&self instanceof ServiceWorkerGlobalScope){
  const origin=self.location.origin;
  let busy=false;
  // Installation and activation never download anything. Explicit page message primes.
  self.addEventListener("message",event=>{
    const port=event.ports[0],source=event.source;
    if(!port||!source||source.url!==origin+"/ui/"||!["prime","remove","status"].includes(event.data))return;
    event.waitUntil((async()=>{
      if(busy){port.postMessage({ok:false,error:"Static cache operation already running"});return;}
      busy=true;
      try{
        if(event.data==="prime")await prime(caches,fetch,origin);
        if(event.data==="remove")await caches.delete(CACHE);
        const available=await caches.has(CACHE)&&await ready(await caches.open(CACHE),origin);
        port.postMessage({ok:true,available});
      }catch(e){port.postMessage({ok:false,error:e.message??"Static cache operation failed"});}
      finally{busy=false;}
    })());
  });
  self.addEventListener("fetch",event=>{
    if(!staticPath(event.request,origin))return;
    event.respondWith((async()=>{
      try{const hit=await cached(caches,event.request,origin);if(hit)return hit;}catch{}
      return fetch(event.request);
    })());
  });
}
