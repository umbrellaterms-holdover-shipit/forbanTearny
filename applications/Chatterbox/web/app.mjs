import {Oxygen,Failure,passage,command,hash,ordinary,documentRead,noteCommand,MAX_EDIT,attachment,attachmentLocators,Recovery,Writes,graphUpdate} from "./oxygen.mjs";
import {OfflineNotes,selection,openOfflineStorage} from "./offline-notes.mjs";
import {authorizeBrowserAudio,runBrowserAudio} from "./audio-placement.mjs";
const $=id=>document.getElementById(id);
let client=null,cursor=null,view=0,detailView=0,polling=false,connecting=false;
let eventRows=[];
const writes=new Writes();let recovery=null,doneWrite=null,dirty=()=>false,refreshControls=()=>{},liveChat=null,disposeView=()=>{},recoveredScreen=false;
let offlineDB=null,offlineView=null,offlineBusy=false,offlineDirty=()=>false;
const blocked=()=>writes.busy||writes.pending!==null||offlineBusy;
function navigate(action){if(blocked()){info("Resolve the submitted command before leaving this view.");return;}if(!dirty()||confirm("Discard unsent changes?"))action();}
function field(label,value="",parent=$("detail")){const wrap=document.createElement("label");wrap.textContent=label;const input=document.createElement("input");input.value=value;wrap.append(input);parent.append(wrap);return input;}
function area(value,parent=$("detail")){const t=document.createElement("textarea");t.value=value;parent.append(t);return t;}
function writeControls(){refreshControls();$("retry").disabled=writes.busy||!writes.pending;$("abandon").disabled=$("retry").disabled;$("write-state").textContent=writes.busy?"Submitting…":writes.pending?"Unconfirmed command · retry or explicitly abandon":" ";}
function submit(write,done){if(blocked()){info("Resolve the previous command first.");return;}try{writes.prepare(write);doneWrite=done;sendPending();}catch(e){report(e,true)}}
function action(route,data,done){if(blocked()){info("Resolve the previous command first.");return;}try{submit(command("POST",route,data),done)}catch(e){report(e,true)}}
async function sendPending(){
  const c=client;if(!c||!cursor||!recovery||!writes.pending||writes.busy)return;
  const write=writes.begin();writeControls();let record,result;
  try{
    record=recovery.prepare(cursor.stream,write);result=await c.send(write);
    if(write.route==="/v1/note"){const body=JSON.parse(write.body);if(result.path!==body.path||result.revision!==await hash(body.text))throw new Error("Unexpected save receipt");}
    if(write.route==="/v1/chat/correction/approve"){
      const body=JSON.parse(write.body);
      if(result.conversation!==body.conversation||result.proposal!==body.proposal||result.digest!==body.digest||
          result.applied!==true||result.historical_receipt!==true||!uuidText(result.mutation_id)||typeof result.path!=="string")throw new Error("Unexpected correction receipt");
    }
    recovery.clear(record);writes.accepted();
  }catch(e){
    if(writes.definite(e)&&record)try{recovery.clear(record)}catch(cleanup){e=cleanup;}
    writes.failed(e);if(!writes.pending)doneWrite=null;if(c===client){writeControls();info(writes.pending?"Outcome unconfirmed · original request retained. "+e.message:e.message);}return;
  }
  const done=doneWrite;doneWrite=null;if(c!==client)return;
  writeControls();info("Oxygen accepted command");
  try{if(done)await done(result)}catch(e){info("Command accepted; view refresh failed. "+e.message)}
}
function recover(record){
  detailClear("Interrupted submitted command");recoveredScreen=true;pre(record.write.method+" "+record.write.route+"\nReceipt "+record.write.id+"\nThe exact submitted body is stored in this tab. Retry only when ready.");
  writes.prepare(record.write,true);doneWrite=r=>{recoveredScreen=false;if(record.write.route==="/v1/chat/correction/approve"){chat(JSON.parse(record.write.body).conversation);info("Historical correction receipt confirmed. Current source may have changed.");}else if(r.path)note(r.path);else if(record.write.route==="/v1/chat/create")chat(r.id);else if(record.write.route==="/v1/chat/send")chat(JSON.parse(record.write.body).id);else if(r.activity_id)activity(r.activity_id);else notes()};writeControls();
}
function abandon(){if(!writes.pending||writes.busy||!confirm("Discard the retry information? This does not cancel or undo server work."))return;try{recovery.discard();writes.abandon();doneWrite=null;writeControls();info("Retry abandoned. Inspect server state before another write.");if(recoveredScreen){recoveredScreen=false;detailClear("Inspect server state");notes();}}catch(e){report(e,true)}}
const status=value=>{$("status").textContent=value};
const info=value=>{$("detail-status").textContent=value};
const showState=state=>status("Oxygen · "+state.state+" · "+state.indexed_notes+" notes · "+state.activities_running+" running");
function button(label,action,parent){const b=document.createElement("button");b.type="button";b.textContent=label;b.addEventListener("click",action);parent.append(b);return b}
function pre(value,parent=$("detail")){const node=document.createElement("pre");node.textContent=value;parent.append(node)}
function listClear(title){$("list-title").textContent=title;$("list").replaceChildren();$("list-controls").replaceChildren();return ++view}
function detailClear(title){disposeView();disposeView=()=>{};dirty=()=>false;liveChat=null;refreshControls=()=>{};$("detail-title").textContent=title;$("detail").replaceChildren();$("detail-controls").replaceChildren();info("");return ++detailView}
function active(c,ticket,detail=false){return c===client&&ticket===(detail?detailView:view)}
function report(error,detail=false){(detail?info:status)(error instanceof Error?error.message:"Request unavailable")}
function paging(page,offset,limit,run){
  if(offset>0)button("Previous",()=>run(Math.max(0,offset-limit)),$("list-controls"));
  if(Number.isSafeInteger(page.next_offset)&&page.next_offset>offset)button("Next",()=>run(page.next_offset),$("list-controls"));
  button("Refresh",()=>run(offset),$("list-controls"));
}
async function notes(offset=0,query=""){
  const c=client;if(!c)return;const ticket=listClear(query?"Search results":"Notes");
  try{
    const page=query?await c.get("/v1/search",{q:query,limit:50}):await c.get("/v1/notes",{offset,limit:100});
    if(!active(c,ticket))return;
    for(const row of page.items){
      const path=query?row.evidence.path:row;
      const excerpt=query?"\n"+row.evidence.text.slice(0,160):"";
      button(path+excerpt,()=>navigate(()=>note(path)),$("list"));
    }
    if(!page.items.length)pre("No matching notes.",$("list"));
    if(!query)paging(page,offset,100,n=>notes(n));else button("Refresh",()=>notes(0,query),$("list-controls"));
    button("New note",()=>navigate(()=>edit({path:"",revision:"missing",text:"",complete:true})),$("list-controls"));
  }catch(e){if(active(c,ticket))report(e);}
}
async function note(path,offset=0,revision=""){
  const c=client;if(!c)return;const ticket=detailClear(path);info("Loading exact passage…");
  try{
    const e=passage(await c.get("/v1/note",{path,offset,limit:18000}),path,offset,revision);
    if(!active(c,ticket,true))return;
    info("Characters "+e.start+"–"+e.end+" of "+e.total+" · revision "+e.revision.slice(0,12));
    if(offset>0)button("Beginning",()=>navigate(()=>note(path)),$("detail-controls"));
    if(e.end<e.total)button("Next passage",()=>navigate(()=>note(path,e.end,e.revision)),$("detail-controls"));
    button("Links",()=>navigate(()=>links(path)),$("detail-controls"));
    if(ordinary(path)&&e.total<=MAX_EDIT)button("Edit",()=>navigate(()=>loadEdit(path)),$("detail-controls"));
    if(ordinary(path)&&e.total<=MAX_EDIT)button("Save for offline access",()=>rememberOffline(c,ticket,path,e.revision),$("detail-controls"));
    const reader=document.createElement("pre");reader.textContent=e.text;$("detail").append(reader);
    const discuss=button("Discuss",()=>{const s=window.getSelection();const selected=s&&reader.contains(s.anchorNode)&&reader.contains(s.focusNode)?s.toString():"";if(selected.length>8000){info("Select at most 8000 characters");return;}action("/v1/chat/create",{archive_enabled:true,discussion:{path,revision:e.revision,selection:selected,linked:true}},r=>chat(r.id));},$("detail-controls"));
    discuss.addEventListener("mousedown",event=>event.preventDefault());
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
async function links(path){
  const c=client;const ticket=detailClear("Links · "+path);
  button("Back to note",()=>navigate(()=>note(path)),$("detail-controls"));
  try{
    const row=await c.get("/v1/links",{path,limit:100});if(!active(c,ticket,true))return;
    for(const direction of ["outgoing","incoming"]){
      const h=document.createElement("h3");h.textContent=direction;$("detail").append(h);
      for(const target of row[direction])button(target,()=>navigate(()=>note(target)),$("detail"));
    }
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
async function loadEdit(path){
  const c=client,ticket=detailClear(path);info("Loading exact revision…");
  try{const base=await documentRead(c,path);if(!active(c,ticket,true)||blocked())return;
    if(!base.complete){info("Large note is read-only");return;}edit(base);
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
function edit(base){
  detailClear(base.path||"New note");const creating=base.revision==="missing",name=field("Relative Markdown path",base.path);name.disabled=!creating;
  const editor=area(base.text);editor.setAttribute("aria-label","Markdown source");editor.rows=18;
  const exact=editor.value===base.text;
  dirty=()=>creating&&!!name.value||editor.value!==base.text;
  const save=button("Save",()=>{try{const path=name.value.trim();submit(noteCommand(base,path,editor.value),()=>note(path));}catch(e){report(e,true)}},$("detail-controls"));
  const inspect=button("Inspect server",async()=>{
    const c=client,ticket=detailView;
    try{const remote=await documentRead(c,base.path);if(!active(c,ticket,true))return;
      const dialog=document.createElement("dialog");const p=document.createElement("pre");p.textContent=remote.complete?remote.text:"Current note exceeds editor limit";dialog.append(p);
      button("Close",()=>dialog.close(),dialog);dialog.addEventListener("close",()=>dialog.remove());document.body.append(dialog);dialog.showModal();
    }catch(e){if(active(c,ticket,true))report(e,true)}
  },$("detail-controls"));inspect.disabled=creating;
  button("Back",()=>navigate(()=>creating?detailClear("Open a note"):note(base.path)),$("detail-controls"));
  refreshControls=()=>{save.disabled=blocked()||!exact;editor.readOnly=blocked()||!exact;name.disabled=!creating||blocked();};
  writeControls();if(!exact)info("Browser text control normalizes this source; editing disabled to preserve exact content.");
}
async function chats(offset=0){
  const c=client;if(!c)return;const ticket=listClear("Conversations");
  try{const page=await c.get("/v1/chats",{offset,limit:50});if(!active(c,ticket))return;
    for(const row of page.items)button(row.title||"Chat",()=>navigate(()=>chat(row.id)),$("list"));
    paging(page,offset,50,chats);button("New chat",()=>navigate(()=>action("/v1/chat/create",{},r=>chat(r.id))),$("list-controls"));
  }catch(e){if(active(c,ticket))report(e)}
}
const uuidText=value=>typeof value==="string"&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
const digestText=value=>typeof value==="string"&&/^[0-9a-f]{64}$/.test(value);
const proposalText=value=>typeof value==="string"&&value.length<=128&&/^(?:[0-9]+-)?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/.test(value);
function correctionPassage(e){
  if(!e||typeof e.path!=="string"||!e.path||!digestText(e.revision)||
      ![e.start,e.end,e.total].every(Number.isSafeInteger)||e.start<0||e.end<e.start||e.end>e.total||
      typeof e.text!=="string"||e.end-e.start!==e.text.length||e.code!==false)throw new Error("Invalid correction evidence");
  return e.path+"\nRevision "+e.revision+"\nCharacters "+e.start+"–"+e.end+" of "+e.total+"\n\n"+e.text;
}
async function reviewCorrection(c,ticket,id,report,eligible,onApplied){
  if(!eligible()||blocked()||!active(c,ticket,true))return;
  const input=window.prompt("Exact proposal journal ID from the challenge activity result");
  if(input===null)return;
  const proposal=input.trim();
  if(!proposalText(proposal)){info("Enter a valid proposal journal ID.");return;}
  try{
    const review=await c.get("/v1/chat/correction/preview",{conversation:id,proposal});
    if(!active(c,ticket,true)||blocked()||!eligible())return;
    if(review.conversation!==id||review.proposal!==proposal||review.report!==report||!digestText(review.digest)||
        !uuidText(review.mutation_id)||review.approval_required!==true||typeof review.status!=="string"||
        typeof review.replacement!=="string"||typeof review.rationale!=="string"||typeof review.uncertainty!=="string"||
        !Array.isArray(review.evidence)||review.evidence.length>32)throw new Error("Correction preview identity or shape mismatch");
    const claim=correctionPassage(review.claim), evidence=review.evidence.map(correctionPassage);
    const dialog=document.createElement("dialog");
    const heading=document.createElement("h3");heading.textContent="Review proposed correction";dialog.append(heading);
    pre("Review document: "+report+"\nProposal: "+proposal+"\nDigest: "+review.digest+"\nJournal status: "+review.status,dialog);
    pre("Original claim\n\n"+claim,dialog);pre("Exact replacement\n\n"+review.replacement,dialog);
    for(let i=0;i<evidence.length;i++)pre("Evidence "+(i+1)+"\n\n"+evidence[i],dialog);
    pre("Rationale\n\n"+review.rationale+"\n\nUncertainty\n\n"+review.uncertainty,dialog);
    pre(review.status==="missing"?"No changes have been applied. Approval changes only the exact source passage after server revalidation.":"This proposal has a historical journal status. Review current source separately; no new application is offered.",dialog);
    button("Close",()=>dialog.close(),dialog);
    if(review.status==="missing")button("Approve exact correction",()=>{
      if(!active(c,ticket,true)||blocked()||!eligible())return;
      if(!confirm("Apply this exact replacement to "+review.claim.path+"? This is a journaled edit; evidence and revisions will be checked again."))return;
      dialog.close();
      action("/v1/chat/correction/approve",{conversation:id,proposal,digest:review.digest,confirmed:true},r=>{
        if(!active(c,ticket,true))return;
        onApplied(r);info("Historical correction receipt confirmed · "+r.mutation_id+". Inspect the source to verify current content.");
      });
    },dialog);
    dialog.addEventListener("close",()=>dialog.remove());document.body.append(dialog);dialog.showModal();
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
function chat(id){
  const c=client,ticket=detailClear("Conversation");if(!c)return;
  const transcript=document.createElement("section");transcript.className="transcript";$("detail").append(transcript);
  const partial=document.createElement("pre");$("detail").append(partial);
  const model=field("Model ID"),prompt=area("");prompt.placeholder="Message";prompt.rows=4;prompt.maxLength=16000;
  const attachmentList=document.createElement("section");$("detail").append(attachmentList);
  const list=[];let ready=false,job="",offset=null,pageStart=0,reading=false,epoch=0,archiveDirty=false,reviewPath="";
  const archive=document.createElement("input");archive.type="checkbox";const archiveLabel=document.createElement("label");archiveLabel.append(archive,document.createTextNode(" Archive navigation"));$("detail").append(archiveLabel);
  archive.addEventListener("change",()=>{archiveDirty=true;refreshControls()});
  const focus=document.createElement("p");$("detail").append(focus);
  dirty=()=>!!prompt.value.trim()||list.length>0||archiveDirty;
  const send=button("Send",()=>{
    if(!prompt.value.trim()||prompt.value.length>16000||!model.value.trim()||model.value.length>200){info("Enter a message and model");return;}
    if(!confirm("Send this message and selected passages through Oxygen? May use configured provider credits."))return;
    action("/v1/chat/send",{id,prompt:prompt.value,model:model.value.trim(),attachments:attachmentLocators(list)},r=>{
      epoch++;ready=false;job=r.activity_id??"";prompt.value="";list.length=0;showAttachments();offset=null;writeControls();refresh();
    });
  },$("detail-controls"));
  const cancel=button("Cancel generation",()=>{if(job&&confirm("Request cancellation of this generation?"))action("/v1/activity/cancel",{id:job},()=>{epoch++;ready=false;writeControls();refresh()})},$("detail-controls"));
  const apply=button("Apply archive setting",()=>action("/v1/chat/context",{id,archive_enabled:archive.checked},()=>{epoch++;archiveDirty=false;ready=false;refresh()}),$("detail-controls"));
  const correction=button("Review proposed correction",()=>{
    const report=reviewPath;
    reviewCorrection(c,ticket,id,report,()=>ready&&!job&&reviewPath===report&&report.startsWith("Investigations/Activities/"),r=>{
      epoch++;ready=false;writeControls();refresh();
      // Keep the user's unsent message and attachments; never navigate automatically.
    });
  },$("detail-controls"));
  const older=button("Older",()=>{offset=Math.max(0,pageStart-12);epoch++;refresh()},$("detail-controls"));
  const latest=button("Latest",()=>{offset=null;epoch++;refresh()},$("detail-controls"));
  const attach=button("Attach passage",async()=>{
    if(blocked()||list.length>=8)return;
    const path=window.prompt("Exact relative Markdown path");if(!path)return;
    const range=window.prompt("Offset, maximum characters","0,4000");if(range===null)return;
    try{const values=range.split(",").map(Number);if(values.length!==2)throw new Error("Use offset,limit");
      const [start,limit]=values;
      if(!Number.isSafeInteger(start)||start<0||!Number.isSafeInteger(limit)||limit<1||limit>18000)throw new Error("Invalid range");
      const item=attachment(await c.get("/v1/note",{path,offset:start,limit}),path,start,limit);
      if(!active(c,ticket,true)||blocked())return;
      attachmentLocators([...list,item]);
      const dialog=document.createElement("dialog");pre(item.preview,dialog);button("Cancel",()=>dialog.close(),dialog);
      button("Attach exact passage",()=>{if(!blocked()&&active(c,ticket,true)){attachmentLocators([...list,item]);list.push(item);showAttachments();writeControls()}dialog.close()},dialog);
      dialog.addEventListener("close",()=>dialog.remove());document.body.append(dialog);dialog.showModal();
    }catch(e){if(active(c,ticket,true))report(e,true)}
  },$("detail-controls"));
  function showAttachments(){
    attachmentList.replaceChildren();
    for(let i=0;i<list.length;i++)button("Remove "+list[i].path+" · "+list[i].length+" chars",()=>{if(!blocked()){list.splice(i,1);showAttachments();writeControls()}},attachmentList);
  }
  refreshControls=()=>{
    send.disabled=blocked()||!ready||!!job||archiveDirty;cancel.disabled=blocked()||!job;
    attach.disabled=blocked()||list.length>=8;prompt.readOnly=blocked();model.disabled=blocked();
    archive.disabled=blocked()||!ready||!!job;apply.disabled=archive.disabled||!archiveDirty;
    correction.disabled=blocked()||!ready||!!job||!reviewPath.startsWith("Investigations/Activities/");
    older.disabled=blocked()||pageStart===0;latest.disabled=blocked()||offset===null;
  };
  async function refresh(){
    if(reading||blocked()||!active(c,ticket,true))return;reading=true;const before=epoch;
    try{
      const q={id,limit:12};if(offset===null)q.tail=true;else q.offset=offset;
      const row=await c.get("/v1/chat",q);
      if(!active(c,ticket,true)||before!==epoch||blocked())return;
      job=row.active&&!row.active.done?row.active.activity_id??"":"";
      $("detail-title").textContent=row.title||"Chat";info(row.total+" messages · "+(job?"generating":"idle"));
      pageStart=row.offset;ready=true;if(!archiveDirty)archive.checked=!!row.archive_enabled;
      reviewPath=row.discussion?.path??"";
      focus.textContent=reviewPath?"Discuss: "+reviewPath:"";
      const signature=JSON.stringify(row.items);
      if(transcript.dataset.signature!==signature){transcript.replaceChildren();transcript.dataset.signature=signature;
        for(const m of row.items){const section=document.createElement("section");section.className="message";const h=document.createElement("h3");h.textContent=m.role+" · "+m.state;section.append(h);pre(m.text,section);
          if(m.characters>m.text.length)button("Read full message",()=>stored(id,m.id,-1),section);
          for(let i=0;i<(m.attachments??[]).length;i++)button("Evidence: "+m.attachments[i].path,()=>stored(id,m.id,i),section);
          transcript.append(section);
        }
      }
      partial.textContent=row.active?.partial?"Live response\n\n"+row.active.partial:"";
      writeControls();
    }catch(e){if(active(c,ticket,true)&&before===epoch&&!blocked()){ready=false;report(e,true);writeControls()}}
    finally{reading=false;if(before!==epoch&&active(c,ticket,true)&&!blocked())refresh()}
  }
  liveChat=refresh;writeControls();refresh();
  c.get("/v1/settings").then(row=>{if(active(c,ticket,true)&&!model.value)model.value=row.settings?.model??""}).catch(()=>{});
}
async function stored(id,message,index,offset=0,revision=""){
  const c=client,ticket=detailView;
  try{
    const q={id,message,offset,limit:18000};if(index>=0)q.index=index;
    const row=await c.get(index<0?"/v1/chat/message":"/v1/chat/attachment",q);
    if(!active(c,ticket,true))return;
    if(row.start!==offset||row.end-row.start!==row.text.length||row.end>row.total||row.end===row.start&&row.end<row.total||revision&&revision!==row.revision)throw new Error("Stored passage changed");
    const dialog=document.createElement("dialog");pre(row.text,dialog);button("Close",()=>dialog.close(),dialog);
    if(row.end<row.total)button("Next passage",()=>{dialog.close();stored(id,message,index,row.end,row.revision??"")},dialog);
    dialog.addEventListener("close",()=>dialog.remove());document.body.append(dialog);dialog.showModal();
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
async function activities(offset=0){
  const c=client;if(!c)return;const ticket=listClear("Activities");
  try{
    const page=await c.get("/v1/activities",{offset,limit:50});if(!active(c,ticket))return;
    for(const row of page.items)button(row.kind+" · "+row.state+"\n"+row.id,()=>navigate(()=>activity(row.id)),$("list"));
    paging(page,offset,50,activities);button("Start Wander",()=>navigate(()=>{const origin=prompt("Optional starting note path (blank for random)","");if(origin!==null&&confirm("Start independent Wander? May use provider credits."))action("/v1/wander/start",{origin:origin.trim()},r=>activity(r.activity_id));}),$("list-controls"));
  }catch(e){if(active(c,ticket))report(e)}
}
async function activity(id){
  const c=client;const ticket=detailClear("Activity · "+id);
  try{
    const row=await c.get("/v1/activity/detail",{id,limit:30});if(!active(c,ticket,true))return;
    const a=row.admission,accounting=row.accounting??{},d=a.detail??{};
    info(a.kind+" · "+a.state);
    button("Refresh",()=>navigate(()=>activity(id)),$("detail-controls"));
    if(["queued","running"].includes(a.state))button("Cancel activity",()=>{if(confirm("Request cancellation?"))action("/v1/activity/cancel",{id},()=>activity(id))},$("detail-controls"));
    if(a.kind==="wander"&&["interrupted","failed","canceled"].includes(a.state))button("Resume Wander",()=>{if(confirm("Resume Wander? May use provider credits."))action("/v1/wander/resume",{id},r=>activity(r.activity_id))},$("detail-controls"));
    if(d.conversation)button("Open chat",()=>navigate(()=>chat(d.conversation)),$("detail-controls"));
    const reportPath=row.wander?.report||d.report;
    if(reportPath)button("Open report",()=>navigate(()=>note(reportPath)),$("detail-controls"));
    pre("Known reported USD: "+(accounting.known_reported_usd??"unknown")+"\nUnknown requests: "+(accounting.unknown_requests??"unknown")+"\nPending requests: "+(accounting.pending_requests??"unknown"));
    pre("\n"+JSON.stringify(d,null,2));
    if(row.agent_activity)pre("\nAgent activity\n"+JSON.stringify(row.agent_activity,null,2));
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
function graph(){
  const c=client,ticket=detailClear("Graph and colony");if(!c)return;
  const canvas=document.createElement("canvas");canvas.className="graph";canvas.tabIndex=0;canvas.setAttribute("aria-label","Document graph. Drag to pan, wheel to zoom, double-click node to read.");$("detail").append(canvas);
  const ctx=canvas.getContext("2d"), stats=document.createElement("p");$("detail").append(stats);
  const form=document.createElement("div");form.className="inline";$("detail").append(form);
  const count=field("Ants","11",form),speed=field("Speed","900",form);
  let frame=null,reading=false,stopped=false,fitNext=true,scale=1,ox=0,oy=0,drag=null;
  const buttons=[];
  function control(label,fn){const b=button(label,fn,$("detail-controls"));buttons.push(b);return b;}
  function number(input,min,max,integer=false){const n=Number(input.value);if(!Number.isFinite(n)||n<min||n>max||integer&&!Number.isInteger(n))throw new Error("Enter a value from "+min+" to "+max);return n;}
  function send(route,body){if(blocked()||!frame)return;action(route,body,()=>tick());}
  function validate(fn){try{fn()}catch(e){report(e,true)}}
  control("Walk",()=>validate(()=>send("/v1/ants/start",{speed:number(speed,100,4000)})));
  control("Pause ants",()=>send("/v1/ants/pause",{}));
  control("Resize",()=>validate(()=>send("/v1/ants/resize",{count:number(count,1,1111,true)})));
  control("Set speed",()=>validate(()=>send("/v1/ants/speed",{speed:number(speed,100,4000)})));
  const forces=control("Toggle forces",()=>frame&&send("/v1/graph/forces",{enabled:!frame.telemetry.forces}));
  const remodel=control("Remodel",()=>{if(frame&&!blocked()&&confirm("Request a model-assisted ant decision? May use provider credits."))action("/v1/ants/remodel",{},r=>activity(r.activity_id));});
  control("Reset layout",()=>{if(frame&&confirm("Reset shared graph layout?"))send("/v1/graph/reset",{epoch:frame.epoch,generation:frame.generation})});
  button("Fit",()=>{fitNext=true;draw()},$("detail-controls"));
  refreshControls=()=>{for(const b of buttons)b.disabled=blocked()||!frame;remodel.disabled=blocked()||!frame?.telemetry.sample_ready||frame.telemetry.busy;forces.textContent=frame?.telemetry.forces?"Pause forces":"Start forces";};
  function draw(){
    const w=canvas.clientWidth,h=canvas.clientHeight,dpr=Math.min(devicePixelRatio||1,2);
    if(!w||!h)return;
    if(canvas.width!==Math.round(w*dpr)||canvas.height!==Math.round(h*dpr)){canvas.width=Math.round(w*dpr);canvas.height=Math.round(h*dpr);}
    ctx.setTransform(dpr,0,0,dpr,0,0);ctx.fillStyle="#171c24";ctx.fillRect(0,0,w,h);if(!frame)return;
    if(fitNext&&frame.nodes.size){
      let x=Infinity,y=Infinity,X=-Infinity,Y=-Infinity;
      for(const n of frame.nodes.values()){x=Math.min(x,n.x);y=Math.min(y,n.y);X=Math.max(X,n.x+n.width);Y=Math.max(Y,n.y+n.height);}
      scale=Math.max(.000001,Math.min(2,(w-24)/Math.max(1,X-x),(h-24)/Math.max(1,Y-y)));ox=(w-(X-x)*scale)/2-x*scale;oy=(h-(Y-y)*scale)/2-y*scale;fitNext=false;
    }
    ctx.strokeStyle="#49586b";ctx.beginPath();
    for(const e of frame.edges.values()){ctx.moveTo(ox+scale*e.sx,oy+scale*e.sy);ctx.lineTo(ox+scale*e.tx,oy+scale*e.ty);}ctx.stroke();
    ctx.font="12px system-ui";
    for(const n of frame.nodes.values()){
      const x=ox+n.x*scale,y=oy+n.y*scale,W=n.width*scale,H=n.height*scale;
      if(x+W<0||y+H<0||x>w||y>h)continue;
      ctx.fillStyle="#26374a";ctx.fillRect(x,y,W,H);ctx.strokeStyle="#6e8b9e";ctx.strokeRect(x,y,W,H);
      if(W>38&&H>14){ctx.fillStyle="#e0ebf2";ctx.fillText(n.title||n.path,x+3,y+12,W-6);}
    }
    ctx.fillStyle="#ffce75";for(const m of frame.markers){ctx.beginPath();ctx.arc(ox+m[1]*scale,oy+m[2]*scale,2.5,0,Math.PI*2);ctx.fill();}
  }
  function point(e){const r=canvas.getBoundingClientRect();return {x:e.clientX-r.left,y:e.clientY-r.top};}
  function hit(p){if(!frame)return null;const x=(p.x-ox)/scale,y=(p.y-oy)/scale;for(const n of frame.nodes.values())if(x>=n.x&&x<=n.x+n.width&&y>=n.y&&y<=n.y+n.height)return n;return null;}
  canvas.addEventListener("wheel",e=>{e.preventDefault();const p=point(e),old=scale;scale=Math.max(.000001,Math.min(20,scale*Math.exp(-e.deltaY*.001)));ox=p.x-(p.x-ox)*scale/old;oy=p.y-(p.y-oy)*scale/old;draw()},{passive:false});
  canvas.addEventListener("pointerdown",e=>{if(e.button!==0)return;const p=point(e);drag={start:p,last:p,base:frame,node:e.shiftKey&&!blocked()?hit(p):null};canvas.setPointerCapture(e.pointerId)});
  canvas.addEventListener("pointermove",e=>{if(!drag)return;const p=point(e);if(!drag.node){ox+=p.x-drag.last.x;oy+=p.y-drag.last.y;draw();}drag.last=p;});
  canvas.addEventListener("pointercancel",()=>{drag=null});
  canvas.addEventListener("pointerup",e=>{if(!drag)return;const {start,node,base}=drag,p=point(e);drag=null;if(node&&base&&!blocked()&&Math.hypot(p.x-start.x,p.y-start.y)>3)send("/v1/graph/arrange",{epoch:base.epoch,generation:base.generation,positions:{[node.path]:{x:node.x+(p.x-start.x)/scale,y:node.y+(p.y-start.y)/scale}}});});
  canvas.addEventListener("dblclick",e=>{const n=hit(point(e));if(n&&!e.shiftKey)navigate(()=>note(n.path))});
  const resize=new ResizeObserver(draw);resize.observe(canvas);
  async function tick(){
    if(stopped||document.hidden||reading||blocked()||!active(c,ticket,true))return;reading=true;
    try{const next=await graphUpdate(c,frame);if(stopped||!active(c,ticket,true)||blocked())return;
      const first=!frame,changed=next!==frame;frame=next;
      if(first){count.value=String(next.telemetry.count);speed.value=String(next.telemetry.speed);}
      stats.textContent=next.nodes.size+" notes · "+next.telemetry.count+" ants · "+next.telemetry.ticks+" ticks · "+(next.telemetry.walking?"walking":"paused");
      info("Pan / zoom · double-click note · Shift-drag to arrange");writeControls();if(changed)draw();
    }catch(e){if(!stopped&&active(c,ticket,true)){info("Graph unavailable · "+e.message);frame=null;writeControls();draw()}}
    finally{reading=false}
  }
  const timer=setInterval(tick,500);disposeView=()=>{stopped=true;clearInterval(timer);resize.disconnect()};writeControls();tick();
}
async function agents(offset=0){
  const c=client;if(!c)return;const ticket=listClear("Agents");
  try{const page=await c.get("/v1/agents",{offset,limit:50});if(!active(c,ticket))return;
    for(const r of page.items)button(r.name+" · "+(r.genome||"no genome"),()=>navigate(()=>agent(r.id)),$("list"));
    paging(page,offset,50,agents);button("Agent activities",()=>agentActivities(),$("list-controls"));
  }catch(e){if(active(c,ticket))report(e)}
}
async function agent(id){
  const c=client,ticket=detailClear("Agent");
  try{const r=await c.get("/v1/agent",{id});if(!active(c,ticket,true))return;
    pre(JSON.stringify(r,null,2));button("Browse agent activities",()=>agentActivities(),$("detail-controls"));
    info("Genome references only; definitions arrive in Build 27.");
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
async function agentActivities(offset=0){
  const c=client,ticket=listClear("Agent activities");
  try{const page=await c.get("/v1/agent-activities",{offset,limit:50});if(!active(c,ticket))return;
    for(const r of page.items)button(r.state+" · "+r.evidence_count+" passages · "+r.id,()=>navigate(()=>agentActivity(r.id)),$("list"));
    paging(page,offset,50,agentActivities);
  }catch(e){if(active(c,ticket))report(e)}
}
async function agentActivity(id,offset=0){
  const c=client,ticket=detailClear("Agent activity");
  try{const r=await c.get("/v1/agent-activity",{id}),page=await c.get("/v1/evidence/list",{id,offset,limit:50});if(!active(c,ticket,true))return;
    pre(JSON.stringify(r,null,2));button("Agent",()=>navigate(()=>agent(r.agent)),$("detail-controls"));
    for(const e of page.items)button(e.path+" · "+e.start+"–"+e.end,()=>navigate(()=>evidence(id,e.id,offset)),$("detail"));
    if(offset>0)button("Previous evidence",()=>navigate(()=>agentActivity(id,Math.max(0,offset-50))),$("detail-controls"));
    if(Number.isSafeInteger(page.next_offset))button("Next evidence",()=>navigate(()=>agentActivity(id,page.next_offset)),$("detail-controls"));
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
async function evidence(id,key,offset){
  const c=client,ticket=detailClear("Stored evidence");button("Back",()=>navigate(()=>agentActivity(id,offset)),$("detail-controls"));
  try{const e=await c.get("/v1/evidence",{id,evidence:key});if(!active(c,ticket,true))return;
    info(e.path+" · "+e.start+"–"+e.end+" · revision "+e.revision);pre(e.text);
    button("Open current source",()=>navigate(()=>note(e.path)),$("detail-controls"));
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
async function investigations(offset=0){
  const c=client,ticket=listClear("Investigations");
  try{const page=await c.get("/v1/investigations",{offset,limit:50});if(!active(c,ticket))return;
    for(const r of page.items)button(r.mode+" · "+r.state+" · "+r.completed+"/"+r.total,()=>navigate(()=>inquiry(r.id)),$("list"));
    paging(page,offset,50,investigations);button("New investigation",()=>navigate(newInquiry),$("list-controls"));
  }catch(e){if(active(c,ticket))report(e)}
}
function selectField(label,options){
  const wrap=document.createElement("label");wrap.textContent=label;const s=document.createElement("select");
  for(const name of options){const o=document.createElement("option");o.value=name;o.textContent=name; s.append(o);}wrap.append(s);$("detail").append(wrap);return s;
}
function newInquiry(){
  const c=client,ticket=detailClear("New investigation");
  const mode=selectField("Mode",["DIRECTED_WANDER","OPEN_TABS","NOTICING","COMPLIMENTS","ARCHITECTURE","DOCUMENTATION"]);
  const scope=selectField("Scope",["WHOLE_VAULT","OPEN_TABS","VAULT_FOLDER"]);
  const folder=field("Vault folder"),objective=area(""),anchors=area(""),rounds=field("Rounds (1–8)","3"),model=field("Model");
  objective.placeholder="Objective (optional)";anchors.placeholder="Exact anchor paths, one per line";
  dirty=()=>!!(folder.value||objective.value||anchors.value);
  const start=button("Start investigation",()=>{
    const paths=[...new Set(anchors.value.split("\n").map(x=>x.trim()).filter(Boolean))],n=Number(rounds.value);
    if(!Number.isInteger(n)||n<1||n>8||paths.length>32||objective.value.length>2000||!model.value.trim()||model.value.length>200||scope.value==="OPEN_TABS"&&!paths.length||scope.value==="VAULT_FOLDER"&&!folder.value.trim()){info("Check scope, anchors, objective, rounds and model");return;}
    if(confirm("Start this inquiry? May use configured provider credits."))action("/v1/investigation/start",{mode:mode.value,scope:scope.value,folder:scope.value==="VAULT_FOLDER"?folder.value.trim():"",objective:objective.value,anchors:paths,rounds:n,model:model.value.trim()},r=>inquiry(r.activity_id));
  },$("detail-controls"));
  refreshControls=()=>{for(const e of [mode,scope,folder,objective,anchors,rounds,model,start])e.disabled=blocked();};writeControls();
  c.get("/v1/settings").then(r=>{if(active(c,ticket,true)&&!model.value)model.value=r.settings?.model??""}).catch(()=>{});
}
async function inquiry(id){
  const c=client,ticket=detailClear("Investigation");
  try{const r=await c.get("/v1/investigation",{id});if(!active(c,ticket,true))return;
    info(r.mode+" · "+r.state+" · "+r.completed+"/"+r.total);pre(r.question||"");
    button("Refresh",()=>navigate(()=>inquiry(id)),$("detail-controls"));
    button("Activity",()=>navigate(()=>activity(id)),$("detail-controls"));
    if(r.resumable)button("Resume",()=>{if(confirm("Resume investigation? May use provider credits."))action("/v1/investigation/resume",{id},()=>inquiry(id))},$("detail-controls"));
    if(["queued","running"].includes(r.state))button("Cancel",()=>{if(confirm("Request cancellation?"))action("/v1/activity/cancel",{id},()=>inquiry(id))},$("detail-controls"));
    for(const reportPath of r.reports??[]){button(reportPath,()=>navigate(()=>note(reportPath)),$("detail"));button("Promote question from "+reportPath,()=>{if(confirm("Promote this report's question into the catalog?"))action("/v1/investigation/promote",{id,report:reportPath},()=>inquiry(id))},$("detail"));}
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
async function operations(){
  const c=client,ticket=detailClear("Oxygen operations");
  try{const state=await c.get("/v1/status"),config=await c.get("/v1/settings"),work=await c.get("/v1/unattended");if(!active(c,ticket,true))return;
    info("Runtime "+state.state+" · "+state.activities_running+" running · "+state.activities_queued+" queued");
    pre("Machine-owned settings (read-only)\n"+JSON.stringify(config.settings,null,2));
    pre("\nUnattended status\n"+JSON.stringify(work,null,2));
    button("Refresh",()=>navigate(operations),$("detail-controls"));
    if(state.state==="ready")button("Pause Oxygen",()=>{if(confirm("Pause Oxygen and request cancellation of active work?"))action("/v1/runtime/pause",{},operations)},$("detail-controls"));
    else button("Resume Oxygen",()=>action("/v1/runtime/resume",{},operations),$("detail-controls"));
    if(work.armed)button("Disarm unattended",()=>action("/v1/unattended/pause",{},operations),$("detail-controls"));
    pre("\nCloud wake/sleep management is not connected yet. This view controls the running runtime only; it does not provision or destroy compute.");
  }catch(e){if(active(c,ticket,true))report(e,true)}
}
async function catalog(offset=0){
  const c=client;if(!c)return;const ticket=listClear("Question catalog");
  try{
    const page=await c.get("/v1/catalog",{offset,limit:100});if(!active(c,ticket))return;
    for(const q of page.items)button((q.enabled?"":"[disabled] ")+q.question,()=>navigate(()=>questionAudio(q)),$("list"));
    paging(page,offset,100,catalog);
  }catch(e){if(active(c,ticket))report(e)}
}
// Common v1 profile, origin-local and credential-free. No implicit fallback, paid work or wake.
const audioCapabilities=["FIELD","MIX","SYNTHESIS","AUDIO_ARTIFACT"];
const capabilities=["KNOWLEDGE","SEARCH","GRAPH","CATALOG","EVIDENCE",...audioCapabilities,"DETERMINISTIC_AGENT","DELIBERATION","INFERENCE","UNATTENDED","SYNC"];
const audioProfileKey="oxygen.placement.v1",MiB=1024*1024;
const modes=["LOCAL_ONLY","PREFER_LOCAL","PREFER_SERVER","SERVER_ONLY"],networks=["OFFLINE","UNMETERED_ONLY","ANY"];
function defaultBrowserProfile(){
  return {version:1,preset:"CUSTOM",rules:Object.fromEntries(capabilities.map(name=>[name,{
    mode:name==="SYNC"?"LOCAL_ONLY":"PREFER_SERVER",fallback:false,network:name==="SYNC"?"OFFLINE":"UNMETERED_ONLY",
    allow_paid:false,max_transfer_bytes:name==="SYNC"?0:MiB,max_local_memory_bytes:128*MiB,allow_background:false,allow_wake:false
  }]))};
}
function loadBrowserProfile(){
  const raw=localStorage.getItem(audioProfileKey);if(raw===null)return defaultBrowserProfile();
  if(raw.length>32768)throw Error("Placement profile exceeds limit");
  const p=JSON.parse(raw);if(p?.version!==1||!["CUSTOM","INDEPENDENT","HYBRID","SERVER_HEAVY"].includes(p.preset)||!p.rules)throw Error("Invalid placement profile");
  if(!Object.hasOwn(p.rules,"AUDIO_ARTIFACT")&&Object.keys(p.rules).length===capabilities.length-1)p.rules.AUDIO_ARTIFACT={...p.rules.MIX};
  if(Object.keys(p.rules).length!==capabilities.length)throw Error("Incomplete placement profile");
  for(const name of capabilities){
    const v=p.rules[name];
    if(!v||Object.keys(v).length!==8||!modes.includes(v.mode)||!networks.includes(v.network)||
      !["fallback","allow_paid","allow_background","allow_wake"].every(k=>typeof v[k]==="boolean")||
      !["max_transfer_bytes","max_local_memory_bytes"].every(k=>Number.isSafeInteger(v[k])&&v[k]>=0))
      throw Error("Invalid placement rule: "+name);
  }
  return p;
}
function audioSettings(){
  const dialog=document.createElement("dialog");const title=document.createElement("h2");title.textContent="Browser audio placement";dialog.append(title);
  pre("Server-heavy defaults. Select local MIX for Web Audio and local SYNTHESIS for device voices. Remote field and mix are not implemented. No paid synthesis or wake is authorized here. Local memory is a per-operation reservation limit, not measured free RAM.",dialog);
  let profile;
  try{profile=loadBrowserProfile();}catch(e){info(e.message);return;}
  const controls=[];
  function select(parent,values,current){const box=document.createElement("select");for(const v of values){const o=document.createElement("option");o.value=v;o.textContent=v;box.append(o);}box.value=current;parent.append(box);return box;}
  for(const name of audioCapabilities){
    const current=profile.rules[name],section=document.createElement("fieldset"),legend=document.createElement("legend");legend.textContent=name;section.append(legend);dialog.append(section);
    const mode=select(section,modes,current.mode),network=select(section,networks,current.network);
    const fallback=document.createElement("input");fallback.type="checkbox";fallback.checked=current.fallback;const label=document.createElement("label");label.append(fallback,document.createTextNode(" Permit explicit alternative site"));section.append(label);
    const transfer=field("Transfer limit (bytes)",String(current.max_transfer_bytes),section),memory=field("Local reservation limit (bytes)",String(current.max_local_memory_bytes),section);
    transfer.type=memory.type="number";transfer.min=memory.min="0";transfer.step=memory.step="1";
    controls.push({name,mode,network,fallback,transfer,memory});
  }
  const message=document.createElement("p");dialog.append(message);
  button("Save audio placement",()=>{
    try{
      // Do not overwrite another tab's changes to non-audio rules.
      const next=loadBrowserProfile();next.preset="CUSTOM";
      for(const row of controls){
        const read=(input,max)=>{const n=Number(input.value);if(!input.value.trim()||!Number.isSafeInteger(n)||n<0||n>max)throw Error("Invalid audio limit");return n;};
        next.rules[row.name]={mode:row.mode.value,network:row.network.value,fallback:row.fallback.checked,allow_paid:false,
          max_transfer_bytes:read(row.transfer,16*MiB),max_local_memory_bytes:read(row.memory,128*MiB),allow_background:false,allow_wake:false};
      }
      localStorage.setItem(audioProfileKey,JSON.stringify(next));
      if(JSON.stringify(loadBrowserProfile())!==JSON.stringify(next))throw Error("Placement save not confirmed");
      dialog.close();info("Audio placement saved; applies to the next explicit operation.");
    }catch(e){message.textContent=e.message;}
  },dialog);
  button("Close",()=>dialog.close(),dialog);dialog.addEventListener("close",()=>dialog.remove());document.body.append(dialog);dialog.showModal();
}
// One reservation per page, including an abandoned view's outstanding network request.
let audioTransferBusy=false;
function questionAudio(q){
  const c=client,ticket=detailClear("Question");pre(q.question);
  if(q.note)button("Open source",()=>navigate(()=>note(q.note)),$("detail-controls"));
  const label=document.createElement("p");$("detail").append(label);
  let meta=null,context=null,source=null,stopped=false,loading=false,generation=0,refreshTicket=0,utterance=null;
  const stop=()=>{generation++;if(source){try{source.stop()}catch{}source.disconnect();source=null;}if(context){context.close().catch(()=>{});context=null;}if(utterance){window.speechSynthesis.cancel();utterance=null;}};
  const hidden=()=>{if(document.hidden){stop();label.textContent="Stopped in background; an outstanding bounded download may finish without playback.";}};
  document.addEventListener("visibilitychange",hidden);
  disposeView=()=>{stopped=true;stop();document.removeEventListener("visibilitychange",hidden)};
  const alive=observed=>!stopped&&observed===generation&&active(c,ticket,true)&&!document.hidden;
  button("Audio placement",()=>{if(!loading&&!blocked()){stop();audioSettings();}},$("detail-controls"));
  const refreshButton=button("Refresh audio metadata",()=>refresh(),$("detail-controls"));
  const render=button("Request server speech (unavailable)",()=>info("Server synthesis requires a verified admission adapter."),$("detail-controls"));render.disabled=true;
  const link=document.createElement("label"),unmetered=document.createElement("input");unmetered.type="checkbox";
  link.append(unmetered,document.createTextNode(" I confirm this connection is unmetered (otherwise treated as metered)"));$("detail").append(link);
  const play=button("Download ready recording and play locally",async()=>{
    if(!meta?.ready||loading||audioTransferBusy||blocked())return;
    stop();const observed=generation;const reviewed=Object.freeze({...meta});loading=true;audioTransferBusy=true;writeControls();
    try{
      const profile=loadBrowserProfile(),bytes=reviewed.bytes;
      if(!Number.isSafeInteger(bytes)||bytes<44||bytes>16*MiB||reviewed.id!==q.id||reviewed.revision!==q.revision||
        !/^[0-9a-f]{64}$/.test(reviewed.cache_key)||typeof AudioContext!=="function")throw Error("No verified ready PCM transport or local Web Audio adapter");
      // Worst case PCM16 expansion: input + native float + 24x resampled float.
      // This intentionally refuses larger clips rather than downloading to discover a budget.
      const memory=51*bytes,cap=Math.min(128*MiB,profile.rules.MIX.max_local_memory_bytes);
      const localFacts={verified:true,foreground:!document.hidden,memory,availableMemory:cap};
      authorizeBrowserAudio(profile,"MIX","LOCAL",localFacts);
      const remoteFacts={verified:client===c&&!!cursor,connected:client===c&&!!cursor,metered:!unmetered.checked,
        foreground:!document.hidden,remoteConsent:true,bytes};
      authorizeBrowserAudio(profile,"AUDIO_ARTIFACT","SERVER",remoteFacts);
      if(!confirm("Download exactly "+bytes+" WAV bytes from the selected server and reserve up to "+memory+
        " bytes of estimated local audio memory? No synthesis, retry or alternate site."))return;
      if(!alive(observed))return;
      // Construct/resume only after both policies and user review, while still in the click handler.
      const ctx=new AudioContext();context=ctx;await ctx.resume();
      if(!alive(observed))return;
      // Recheck passive facts and profile after the await, before transport.
      const fresh=loadBrowserProfile();
      if(JSON.stringify(fresh)!==JSON.stringify(profile))throw Error("Placement changed; review again");
      authorizeBrowserAudio(fresh,"MIX","LOCAL",{...localFacts,foreground:!document.hidden});
      const audio=await runBrowserAudio(fresh,"AUDIO_ARTIFACT","SERVER",{...remoteFacts,connected:client===c&&!!cursor,
        metered:!unmetered.checked,foreground:!document.hidden},admission=>c.audio(reviewed,admission.bytes,memory));
      if(!alive(observed))return;
      if(JSON.stringify(loadBrowserProfile())!==JSON.stringify(profile))throw Error("Placement changed before decode");
      authorizeBrowserAudio(profile,"MIX","LOCAL",{...localFacts,foreground:!document.hidden});
      const decoded=await ctx.decodeAudioData(audio);
      if(!alive(observed))return;
      source=ctx.createBufferSource();source.buffer=decoded;source.connect(ctx.destination);source.onended=()=>{if(alive(observed)){stop();label.textContent="Playback finished";}};
      source.start();label.textContent="Playing downloaded recording locally";
    }catch(e){if(alive(observed)){stop();report(e,true)}}finally{loading=false;audioTransferBusy=false;if(!stopped)writeControls();}
  },$("detail-controls"));
  const local=button("Speak on this device",async()=>{
    if(blocked()||loading||audioTransferBusy)return;
    stop();const observed=generation;
    try{
      if(!("speechSynthesis" in window)||typeof SpeechSynthesisUtterance!=="function"||typeof q.question!=="string"||q.question.length>16000)
        throw Error("Bounded device speech unavailable");
      const voice=window.speechSynthesis.getVoices().find(v=>v.localService===true);
      if(!voice)throw Error("No browser-reported local voice; no network fallback");
      const profile=loadBrowserProfile(),memory=32*MiB,cap=Math.min(128*MiB,profile.rules.SYNTHESIS.max_local_memory_bytes);
      const facts={verified:voice.localService===true,foreground:!document.hidden,memory,availableMemory:cap};
      authorizeBrowserAudio(profile,"SYNTHESIS","LOCAL",facts);
      if(!confirm("Speak using the browser-reported local voice "+voice.name+"? Estimated 32 MiB application reservation; actual device engine memory is not measured."))return;
      if(!alive(observed)||JSON.stringify(loadBrowserProfile())!==JSON.stringify(profile))throw Error("Audio placement or view changed");
      await runBrowserAudio(profile,"SYNTHESIS","LOCAL",{...facts,foreground:!document.hidden},()=>{
        const u=new SpeechSynthesisUtterance(q.question);u.voice=voice;utterance=u;
        u.onend=()=>{if(alive(observed)){utterance=null;label.textContent="Playback finished";}};
        u.onerror=()=>{if(alive(observed)){utterance=null;label.textContent="Device speech unavailable";}};
        window.speechSynthesis.speak(u);label.textContent="Playing device voice";
      });
    }catch(e){if(alive(observed))report(e,true);}
  },$("detail-controls"));
  button("Stop playback",()=>{stop();label.textContent=loading?"Playback stopped; bounded download may finish.":"Playback stopped.";},$("detail-controls"));
  refreshControls=()=>{render.disabled=true;refreshButton.disabled=blocked()||loading;play.disabled=blocked()||loading||!meta?.ready;local.disabled=blocked()||loading;};
  async function refresh(){
    if(blocked()||loading)return;
    stop();meta=null;writeControls();const observed=++refreshTicket;
    try{const row=await c.get("/v1/speech",{id:q.id});if(stopped||observed!==refreshTicket||!active(c,ticket,true))return;
      if(row.id!==q.id||row.revision!==q.revision){label.textContent="Question changed; reopen from catalog";}
      else{meta=row;label.textContent="Server speech · "+row.engine+" · "+(row.ready?"ready ("+row.bytes+" bytes)":row.pending?"rendering":row.failure||"not rendered");}writeControls();
    }catch(e){if(!stopped&&active(c,ticket,true))report(e,true)}
  }
  label.textContent="Refresh metadata explicitly before downloading. Server synthesis and remote mix are unavailable.";
  writeControls();
}
// Saved-note controls are intentionally separate from the live workspace. No automatic
// connect, refresh, dispatch or background retry is performed by this screen.
const scopeEqual=(a,b)=>JSON.stringify(a)===JSON.stringify(b);
async function verifiedOfflineScope(c){
  if(!c||c!==client||!cursor)throw Error("Connect to the exact saved replica first");
  const stream=cursor.stream,identity=await c.get("/v1/identity");
  if(c!==client||cursor?.stream!==stream||identity.event_stream!==stream)throw Error("Selected replica changed");
  return selection(location.origin,identity.vault_id,identity.replica_id,stream);
}
async function offlineStorage(){
  if(!offlineDB)offlineDB=await openOfflineStorage();
  return offlineDB;
}
const offlineStatus=text=>{$("offline-status").textContent=text;};
function offlineGuard(action){
  if(offlineBusy)return;
  if(offlineDirty()&&!confirm("Discard unsaved text from this view? Persisted drafts are retained."))return;
  runOffline(action);
}
async function runOffline(action){
  if(offlineBusy||writes.busy||writes.pending)return;
  offlineBusy=true;
  try{await action();}catch(e){offlineStatus(e.message??"Offline operation failed");}
  finally{offlineBusy=false;writeControls();}
}
async function rememberOffline(c,ticket,path,revision){
  if(blocked()||!active(c,ticket,true)||!confirm("Save this complete note in this browser's local storage? It may persist after logout and is not encrypted."))return;
  offlineBusy=true;
  try{
    const scope=await verifiedOfflineScope(c),doc=await documentRead(c,path);
    if(!active(c,ticket,true)||doc.revision!==revision||!scopeEqual(scope,await verifiedOfflineScope(c)))throw Error("Viewed note or selected replica changed");
    const store=new OfflineNotes(scope,await offlineStorage());
    if(!active(c,ticket,true))throw Error("Note view changed");
    await store.remember(scope,doc);
    if(active(c,ticket,true))info("Saved verified revision for offline access.");
  }catch(e){if(active(c,ticket,true))report(e,true);}
  finally{offlineBusy=false;writeControls();}
}
function clearOfflineDetail(){
  offlineDirty=()=>false;$("offline-detail").replaceChildren();
}
async function chooseOfflineScopes(){
  offlineView=null;$("offline-remove-scope").hidden=true;clearOfflineDetail();$("offline-list").replaceChildren();$("offline-search").hidden=true;$("offline-scope").textContent="";
  const db=await offlineStorage(),scopes=await db.scopes(location.origin);
  for(const scope of scopes)button("Vault "+scope.vault+"\nReplica "+scope.replica+"\nStream "+scope.stream,
    ()=>offlineGuard(()=>selectOfflineScope(scope)),$("offline-list"));
  if(!scopes.length)pre("No saved notes. Connect and explicitly save a note first.",$("offline-list"));
  offlineStatus("Choose a previously saved replica. Selecting it does not contact the server.");
}
async function selectOfflineScope(scope){
  const candidate=new OfflineNotes(scope,await offlineStorage());await candidate.read();
  offlineView=candidate;$("offline-remove-scope").hidden=false;$("offline-scope").textContent="Saved replica "+scope.replica+" · stream "+scope.stream;
  $("offline-query").value="";$("offline-search").hidden=false;clearOfflineDetail();
  await offlineList("");offlineStatus("Saved data may be stale. No automatic synchronization.");
}
async function offlineList(query){
  const store=offlineView;if(!store)return;
  const rows=await store.search(query);$("offline-list").replaceChildren();
  for(const row of rows)button(row.path+(row.pending?" · unconfirmed":row.dirty?" · draft":""),()=>offlineGuard(()=>offlineNote(row.path)),$("offline-list"));
  if(!rows.length)pre("No matching saved notes.",$("offline-list"));
}
async function offlineNote(path){
  const store=offlineView;if(!store)return;
  const state=await store.read(),row=state.notes.find(n=>n.path===path);
  if(!row)throw Error("Saved note no longer exists");
  clearOfflineDetail();const panel=$("offline-detail");
  const title=document.createElement("h2");title.textContent=path;panel.append(title);
  pre("Verified base "+row.revision+(row.pending?"\nSubmitted command outcome unconfirmed":row.draft!==null?"\nLocal draft, not sent":"\nSaved copy, may be stale"),panel);
  const text=row.draft??row.text,editor=area(text,panel);editor.rows=18;editor.setAttribute("aria-label","Saved Markdown");
  const exact=editor.value===text;editor.readOnly=!exact||row.pending!==null;offlineDirty=()=>editor.value!==text&&exact&&row.pending===null;
  if(!exact)pre("This browser normalizes the source text; editing disabled to preserve exact content.",panel);
  const save=button("Save local draft",()=>runOffline(async()=>{
    const reviewed=editor.value;editor.readOnly=true;
    try{await store.draft(path,row.revision,reviewed,row.draft);offlineDirty=()=>false;await offlineList($("offline-query").value);await offlineNote(path);offlineStatus("Draft saved locally. Nothing sent.");}
    finally{if(editor.isConnected)editor.readOnly=!exact||row.pending!==null;}
  }),panel);save.disabled=!exact||row.pending!==null;
  button("Inspect verified base",()=>{const dialog=document.createElement("dialog");pre(row.text,dialog);button("Close",()=>dialog.close(),dialog);dialog.addEventListener("close",()=>dialog.remove());document.body.append(dialog);dialog.showModal();},panel);
  if(row.draft!==null){
    const send=button(row.pending?"Retry exact submitted command":"Submit saved draft to connected replica",()=>runOffline(async()=>{
      if(offlineDirty())throw Error("Save or discard unsaved text first");
      const c=client;if(!c)throw Error("Return and reconnect to the saved replica first");
      if(!scopeEqual(store.scope,await verifiedOfflineScope(c)))throw Error("Connected replica is not the saved replica");
      if(!confirm("Send this exact saved draft to the selected replica? The base revision will be checked. No automatic retry."))return;
      editor.readOnly=true;
      try{
        const write=await store.prepare(path,row.revision,row.draft);
        if(!scopeEqual(store.scope,await verifiedOfflineScope(c)))throw Error("Replica changed before dispatch; exact command retained");
        const receipt=await c.send(write);
        await store.confirm(store.scope,write,receipt);
        await offlineList($("offline-query").value);await offlineNote(path);offlineStatus("Exact save receipt verified and saved locally.");
      }catch(e){
        // Persisted command remains even on conflict, malformed response or local receipt-write failure.
        await offlineList($("offline-query").value);await offlineNote(path);
        throw Error("Save not confirmed; inspect the server or retry the exact saved command. "+e.message);
      }finally{if(editor.isConnected)editor.readOnly=!exact||row.pending!==null;}
    }),panel);send.disabled=!client;
    if(row.pending)button("Abandon retry (keep draft)",()=>runOffline(async()=>{
      if(!confirm("Abandon the saved retry key? This does not cancel or undo server work. Inspect the current server revision before submitting again."))return;
      await store.abandon(path,row.pending);await offlineList($("offline-query").value);await offlineNote(path);offlineStatus("Retry abandoned; draft retained.");
    }),panel);
    const inspect=button("Inspect current server revision",()=>offlineGuard(async()=>{
      const c=client,scope=await verifiedOfflineScope(c);
      if(!scopeEqual(scope,store.scope))throw Error("Connected replica is not the saved replica");
      const remote=await documentRead(c,path);
      if(!remote.complete||!scopeEqual(scope,await verifiedOfflineScope(c)))throw Error("Server note unavailable or changed");
      const dialog=document.createElement("dialog");pre("Saved base "+row.revision+"\n"+row.text,dialog);
      pre("\nSaved draft\n"+row.draft,dialog);pre("\nCurrent server "+remote.revision+"\n"+remote.text,dialog);
      if(row.pending===null){
        const merged=area(row.draft,dialog);merged.rows=10;merged.setAttribute("aria-label","Explicit merged draft");
        const apply=button("Use reviewed server base and merged draft",()=>runOffline(async()=>{
          if(merged.value!==row.draft&&merged.value.length>MAX_EDIT)throw Error("Merged draft too large");
          if(!confirm("Use the displayed server revision as the new base and save the merged text locally? Nothing will be sent."))return;
          const fresh=await documentRead(c,path);
          if(!fresh.complete||fresh.revision!==remote.revision||!scopeEqual(scope,await verifiedOfflineScope(c)))throw Error("Server changed; reopen review");
          await store.rebase(scope,path,row.revision,row.draft,fresh,merged.value);dialog.close();
          await offlineList($("offline-query").value);await offlineNote(path);offlineStatus("Merged draft saved locally against reviewed server revision.");
        }),dialog);apply.disabled=merged.value!==row.draft;
      }else pre("\nUnconfirmed command must be resolved or explicitly abandoned before changing its base.",dialog);
      button("Close",()=>dialog.close(),dialog);dialog.addEventListener("close",()=>dialog.remove());document.body.append(dialog);dialog.showModal();
    }),panel);inspect.disabled=!client;
  }else if(row.pending===null)button("Remove clean saved copy",()=>runOffline(async()=>{
    if(offlineDirty())throw Error("Save or discard unsaved text first");
    if(!confirm("Remove this saved browser copy? The server document is unchanged."))return;
    await store.removeClean(path);clearOfflineDetail();await offlineList($("offline-query").value);offlineStatus("Saved copy removed.");
  }),panel);
}
async function openOfflineWorkspace(){
  if(connecting||shellBusy||blocked()||!$("offline-workspace").hidden)return;
  if(dirty()&&!confirm("Discard unsent live-editor changes?"))return;
  await runOffline(async()=>{
    await offlineStorage();detailClear("Open a note or activity");view++;
    $("connect").hidden=true;$("workspace").hidden=true;$("offline-workspace").hidden=false;
    await chooseOfflineScopes();
  });
  if($("offline-workspace").hidden)$("connection-error").textContent=$("offline-status").textContent;
}
function closeOfflineWorkspace(){
  if(offlineBusy||offlineDirty()&&!confirm("Discard unsaved local editor text? Persisted drafts are retained."))return;
  clearOfflineDetail();offlineView=null;$("offline-workspace").hidden=true;$("connect").hidden=!!client;$("workspace").hidden=!client;
  if(client)notes();
}
$("offline-open").addEventListener("click",openOfflineWorkspace);
$("offline-connected").addEventListener("click",openOfflineWorkspace);
$("offline-close").addEventListener("click",closeOfflineWorkspace);
$("offline-scopes").addEventListener("click",()=>offlineGuard(chooseOfflineScopes));
$("offline-remove-scope").addEventListener("click",()=>offlineGuard(async()=>{
  if(!offlineView||!confirm("Remove this empty saved replica scope? Saved notes and drafts must be resolved individually first."))return;
  await offlineView.removeEmptyScope();await chooseOfflineScopes();
}));
let shellBusy=false;
async function shellMessage(worker,command){
  const channel=new MessageChannel();
  return new Promise((resolve,reject)=>{
    const timer=setTimeout(()=>{channel.port1.close();reject(Error("Offline cache result unconfirmed; inspect or retry explicitly."));},100000);
    channel.port1.onmessage=event=>{
      clearTimeout(timer);channel.port1.close();
      const result=event.data;if(result?.ok===true)resolve(result);else reject(Error(result?.error??"Offline cache refused"));
    };
    try{worker.postMessage(command,[channel.port2]);}
    catch(e){clearTimeout(timer);channel.port1.close();reject(e);}
  });
}
async function activeShell(registration){
  if(registration.active?.state==="activated")return registration.active;
  const worker=registration.installing??registration.waiting??registration.active;
  if(!worker)throw Error("Offline worker unavailable");
  return new Promise((resolve,reject)=>{
    const finish=(error)=>{clearTimeout(timer);worker.removeEventListener("statechange",check);error?reject(error):resolve(worker);};
    const check=()=>{if(worker.state==="activated")finish();else if(worker.state==="redundant")finish(Error("Offline worker failed to install"));};
    const timer=setTimeout(()=>finish(Error("Offline worker is waiting; close other application tabs and retry explicitly.")),15000);
    worker.addEventListener("statechange",check);check();
  });
}
async function changeShell(enable){
  if(shellBusy||connecting||client||offlineBusy||!$("offline-workspace").hidden)return;
  if(!("serviceWorker" in navigator)||!isSecureContext||location.pathname!=="/ui/"||location.search||location.hash){
    $("connection-error").textContent="Offline startup requires the trusted secure /ui/ application page.";return;
  }
  if(!confirm(enable?"Download and retain only the public application interface for offline startup? No vault notes or credentials are downloaded. The cached interface remains until removed.":"Remove the static offline application cache? Saved notes and drafts remain in IndexedDB."))return;
  shellBusy=true;$("offline-shell-enable").disabled=true;$("offline-shell-remove").disabled=true;
  try{
    const expected=new URL("./offline-shell.mjs",location.href).href;
    let registration=await navigator.serviceWorker.getRegistration(location.href);
    if(registration&&(registration.scope!==location.origin+"/ui/"||
        [registration.active,registration.waiting,registration.installing].some(w=>w&&w.scriptURL!==expected)))throw Error("Different service worker owns this page; not replaced");
    if(enable)registration=await navigator.serviceWorker.register(expected,{scope:"/ui/",type:"module",updateViaCache:"none"});
    if(!registration){$("connection-error").textContent="No offline application worker registered.";return;}
    const worker=await activeShell(registration),result=await shellMessage(worker,enable?"prime":"remove");
    if(enable&&!result.available||!enable&&result.available)throw Error("Static cache state not confirmed");
    if(!enable)await registration.unregister();
    $("connection-error").textContent=enable?"Static interface saved. Reopen or reload this exact /ui/ address to use it offline. No notes were downloaded.":"Static interface cache removed; saved notes retained. Reload online to update the application.";
  }catch(e){$("connection-error").textContent=e.message??"Offline startup unavailable";}
  finally{shellBusy=false;$("offline-shell-enable").disabled=false;$("offline-shell-remove").disabled=false;}
}
$("offline-shell-enable").addEventListener("click",()=>changeShell(true));
$("offline-shell-remove").addEventListener("click",()=>changeShell(false));
$("offline-search").addEventListener("submit",e=>{e.preventDefault();offlineGuard(async()=>{clearOfflineDetail();await offlineList($("offline-query").value);});});
function events(){
  listClear("Recent semantic events");detailClear("Event observer");
  pre(eventRows.length?eventRows.map(e=>e.sequence+" · "+e.type).join("\n"):"No events observed since connecting.");
  button("Refresh event view",events,$("detail-controls"));
}
async function poll(){
  if(document.hidden||polling||!client||!cursor||!$("offline-workspace").hidden)return;
  const c=client;polling=true;
  try{
    const page=await c.events(cursor);if(c!==client)return;
    cursor=page.cursor;eventRows=eventRows.concat(page.events).slice(-100);
    const state=await c.get("/v1/status");if(c===client){showState(state);if(liveChat&&!blocked())liveChat();}
  }catch(e){
    if(c!==client)return;
    if(e instanceof Failure&&e.code==="resnapshot_required"){
      try{const fresh=await c.cursor();if(c===client){cursor=fresh;eventRows=[];status("Event cursor reset · refresh current resources");}}
      catch(error){if(c===client)report(error);}
    }else status(e instanceof Failure&&e.code==="vault_identity_changed"?"Vault identity changed · disconnect and reconnect":"Connection interrupted · retrying");
  }finally{polling=false}
}
$("connection").addEventListener("submit",async e=>{
  e.preventDefault();if(connecting||client||offlineBusy||shellBusy||!$("offline-workspace").hidden)return;connecting=true;$("connection-error").textContent="";
  const submit=e.currentTarget.querySelector("button");submit.disabled=true;let candidate;
  try{
    candidate=new Oxygen(location.origin,$("token").value.trim());const initial=await candidate.connect();recovery=new Recovery(sessionStorage,location.origin);const saved=recovery.read();if(saved&&saved.stream!==initial.cursor.stream)throw new Error("Saved command belongs to another vault. Reconnect to that vault or explicitly discard recovery.");
    client=candidate;cursor=initial.cursor;eventRows=[];$("token").value="";$("connect").hidden=true;$("workspace").hidden=false;
    showState(initial.status);if(saved)recover(saved);else await notes();
  }catch(error){candidate?.close();$("connection-error").textContent=error.message??"Connection unavailable";}
  finally{connecting=false;submit.disabled=false}
});
function disconnect(){
  const c=client;client=null;cursor=null;view++;detailView++;eventRows=[];c?.close();
  $("workspace").hidden=true;$("connect").hidden=false;$("list").replaceChildren();$("list-controls").replaceChildren();detailClear("Open a note or activity");$("query").value="";status("Disconnected · Oxygen continues");
}
$("disconnect").addEventListener("click",()=>navigate(disconnect));
$("retry").addEventListener("click",sendPending);$("abandon").addEventListener("click",abandon);
$("discard-recovery").addEventListener("click",()=>{if(connecting||!confirm("Discard saved submitted command from this tab? This does not undo server work."))return;try{new Recovery(sessionStorage,location.origin).discard();$("connection-error").textContent="Recovery discarded."}catch(e){$("connection-error").textContent=e.message}});
$("notes").addEventListener("click",()=>notes());$("activities").addEventListener("click",()=>activities());$("catalog").addEventListener("click",()=>catalog());$("events").addEventListener("click",()=>navigate(events));$("chats").addEventListener("click",()=>chats());
$("graph").addEventListener("click",()=>navigate(graph));$("agents").addEventListener("click",()=>agents());$("investigations").addEventListener("click",()=>investigations());$("operations").addEventListener("click",()=>navigate(operations));
$("search").addEventListener("submit",e=>{e.preventDefault();const q=$("query").value.trim();if(q.length<=300)notes(0,q)});
document.addEventListener("visibilitychange",()=>{if(!document.hidden)poll()});
setInterval(poll,5000);
window.addEventListener("beforeunload",e=>{if(dirty()||offlineDirty()||blocked()){e.preventDefault();e.returnValue=""}});
window.addEventListener("pagehide",()=>{disposeView();client?.close();client=null;cursor=null;offlineDB?.close();offlineDB=null});
window.addEventListener("pageshow",e=>{if(e.persisted){location.reload()}});writeControls();
