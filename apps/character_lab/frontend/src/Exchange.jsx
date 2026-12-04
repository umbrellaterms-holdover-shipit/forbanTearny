import React, {useState} from 'react';
import {Download, Upload, RefreshCw, X, Plus, Check} from 'lucide-react';

const excerpt = (text='', limit=190) => text.length>limit ? text.slice(0,limit).trimEnd()+'…' : text;
function downloadJson(payload, filename){
  const url=URL.createObjectURL(new Blob([JSON.stringify(payload,null,2)],{type:'application/json'}));
  const a=document.createElement('a'); a.href=url; a.download=filename; a.click(); URL.revokeObjectURL(url);
}

export function ReflectionReview({reflections,name,api,act,busy}){
  return reflections.map(r=><section className="work-panel reflection-review" key={r.id}>
    <div className="panel-title"><h2>Reflection</h2><small>{new Date(r.created_at).toLocaleDateString()}</small></div>
    <p className="reflection-summary">{excerpt(r.summary||r.analysis)||`${r.proposals.length} candidates to review.`}</p>
    {!!r.findings?.length&&<ul className="findings">{r.findings.slice(0,3).map((f,i)=><li key={i}><strong>{excerpt(f.relationship)}</strong>{(f.behavior||f.motivation)&&<dl><dt>Behavior</dt><dd>{excerpt(f.behavior)}</dd><dt>Motivation</dt><dd>{excerpt(f.motivation)}</dd></dl>}</li>)}</ul>}
    <details className="analysis-details"><summary>Full analysis & findings</summary><div className="reading-text"><p>{r.analysis||'No additional analysis.'}</p>{r.findings?.map((f,i)=><div key={i}><h4>{f.relationship}</h4><p>{f.behavior}</p><p>{f.motivation}</p></div>)}</div></details>
    <div className="proposal-grid">{r.proposals.map((p,i)=><ReflectionCandidate key={i} proposal={p} name={name} busy={busy} review={(action,edits)=>act(()=>api(`reflections/${r.id}/proposals/${i}`,{action,edits}))} reroll={update=>act(async()=>{const result=await api(`reflections/${r.id}/proposals/${i}`,{action:'reroll_name'});update(result.proposals[i].name);})}/>)}</div>
    {!r.proposals.length&&<p className="hint">This reflection proposed no new characters.</p>}
  </section>);
}

function ReflectionCandidate({proposal:p,name,busy,review,reroll}){
  const [edited,setEdited]=useState({name:p.name,description:p.description});
  return <article className="proposal candidate-card"><span className="eyebrow">{p.status}</span><h3>{edited.name}</h3>
    <div className="candidate-sources"><strong>Sources</strong><div>{p.source_ids.map(id=><span className="source-tag" key={id}>{name(id)}</span>)}</div></div>
    <h4>Behavior ↔ motivation</h4><p className="candidate-relationship">{excerpt(p.relationship||p.description)||'Review the synthesis details to explore this relationship.'}</p>
    {p.status==='proposed'&&<div className="actions"><button className="primary" disabled={busy} onClick={()=>review('accept',edited)}><Check size={15}/> Accept</button><button disabled={busy} onClick={()=>review('reject')}>Reject</button><button disabled={busy} onClick={()=>reroll(name=>setEdited(current=>({...current,name})))}><RefreshCw size={14}/> Reroll Name</button></div>}
    <details><summary>Description, principles & explanation</summary><div className="reading-text"><p>{p.description}</p>{p.principles&&<><h4>Principles</h4><p>{p.principles}</p></>}{p.explanation&&<><h4>Explanation</h4><p>{p.explanation}</p></>}</div></details>
    {p.status==='proposed'&&<details><summary>Edit candidate</summary><label>Name<input value={edited.name} onChange={e=>setEdited({...edited,name:e.target.value})}/></label><label>Description<textarea value={edited.description} onChange={e=>setEdited({...edited,description:e.target.value})}/></label></details>}
  </article>;
}

export function GenerateCharacters({api,act,busy,onClose,onCreated,errorMessage}){
  const [movies,setMovies]=useState(''),[names,setNames]=useState(''),[descriptions,setDescriptions]=useState(''),[count,setCount]=useState(3);
  const lines=text=>text.split('\n').map(s=>s.trim()).filter(Boolean);
  return <div className="overlay" onClick={onClose}><div className="dialog" role="dialog" aria-modal="true" aria-label="Generate characters" onClick={e=>e.stopPropagation()}><button className="close" aria-label="Close generation dialog" onClick={onClose}><X size={20}/></button><h2>Bring new voices into the lab</h2><p>Provide any combination of films, names, or an idea. ChatGPT will return candidates for your review.</p><form onSubmit={e=>{e.preventDefault();act(async()=>{const r=await api('bridge/requests',{operation:'create_characters',movie_titles:lines(movies),character_names:lines(names),descriptions,count:Number(count)});onCreated(r);onClose();});}}>
    {errorMessage&&<p role="alert" className="error">{errorMessage}</p>}<label>Movie titles <small>one per line</small><textarea placeholder={'Arrival\nSpirited Away'} value={movies} onChange={e=>setMovies(e.target.value)}/></label>
    <label>Reference character names <small>optional, one per line</small><textarea placeholder="Characters from the source material you want to explore" value={names} onChange={e=>setNames(e.target.value)}/></label>
    <label>Descriptions or direction <small>optional</small><textarea placeholder="Or describe the kinds of fictional characters you want…" value={descriptions} onChange={e=>setDescriptions(e.target.value)}/></label>
    <label>Number of candidates<input type="number" min="1" max="30" required value={count} onChange={e=>setCount(e.target.value)}/></label>
    <button className="primary" disabled={busy||!(movies.trim()||names.trim()||descriptions.trim())}><Plus size={16}/> Queue character request</button><p className="hint">Names are assigned independently after import. You can reroll or edit each name before accepting. Nothing is added to the population until you accept it.</p>
  </form></div></div>;
}

export function GenerationReview({requests,api,act,busy,onQuestionAccepted}){
  const characters=requests.flatMap(r=>(r.character_proposals||[]).map((p,i)=>({p,i,r,kind:'characters'})));
  const questions=requests.flatMap(r=>(r.question_proposals||[]).map((p,i)=>({p,i,r,kind:'questions'})));
  async function review(entry,action,edits,allowDuplicate=false,onDuplicate,onName){
    await act(async()=>{try{const result=await api(`bridge/requests/${entry.r.id}/proposals/${entry.kind}/${entry.i}`,{action,edits,allow_duplicate:allowDuplicate});if(entry.kind==='questions'&&action==='accept')onQuestionAccepted(result.question_proposals[entry.i].question_id);if(action==='reroll_name'&&onName)onName(result.character_proposals[entry.i].name);}catch(error){if(error.details?.duplicates&&onDuplicate){onDuplicate(error.details.duplicates);return;}throw error;}});
  }
  const render=entry=><GenerationCandidate key={entry.r.id+entry.kind+entry.i} entry={entry} busy={busy} review={(...args)=>review(entry,...args)}/>;
  return [['Character candidates',characters],['Suggested questions',questions]].map(([title,entries])=>entries.length>0&&<section className="work-panel" key={title}><h2>{title} <small>{entries.filter(e=>e.p.status==='proposed').length} awaiting review</small></h2><div className="proposal-grid">{entries.filter(e=>e.p.status==='proposed').map(render)}</div>{entries.every(e=>e.p.status!=='proposed')&&<p className="hint">All candidates reviewed.</p>}{entries.some(e=>e.p.status!=='proposed')&&<details><summary>Reviewed proposals</summary><div className="proposal-grid">{entries.filter(e=>e.p.status!=='proposed').map(render)}</div></details>}</section>);
}

function GenerationCandidate({entry:{p,kind},busy,review}){
  const character=kind==='characters';
  const [edited,setEdited]=useState(character?{name:p.name,description:p.description}:{text:p.text});
  const [allowDuplicate,setAllowDuplicate]=useState(false);
  const [serverDuplicates,setServerDuplicates]=useState([]);
  const duplicates=serverDuplicates.length?serverDuplicates:(p.likely_duplicates||[]);
  return <article className="proposal candidate-card"><span className="eyebrow">{character?'Source character':p.status}</span><h3>{character?edited.name:edited.text}</h3>{character?<><p>{excerpt(edited.description)}</p>{p.origin&&<p className="origin">From {p.origin}</p>}</>:<p>{p.rationale}</p>}
    {p.status==='proposed'&&<>{character&&!!duplicates.length&&<div className="duplicate-warning"><strong>Possible duplicate</strong><p>{duplicates.map(d=>d.name).join(', ')}</p><label className="check-label"><input type="checkbox" checked={allowDuplicate} onChange={e=>setAllowDuplicate(e.target.checked)}/> Keep as a separate character</label></div>}
    <div className="actions"><button className="primary" disabled={busy||(character&&!!duplicates.length&&!allowDuplicate&&edited.name===p.name)} onClick={()=>review('accept',edited,allowDuplicate,setServerDuplicates)}>Accept {character?'character':'question'}</button><button disabled={busy} onClick={()=>review('reject')}>Reject</button>{character&&<button disabled={busy} onClick={()=>review('reroll_name',undefined,false,undefined,name=>{setEdited(current=>({...current,name}));setServerDuplicates([]);setAllowDuplicate(false);})}><RefreshCw size={14}/> Reroll Name</button>}</div>
    <details><summary>Edit {character?'character':'question'}</summary>{character?<><label>Name<input value={edited.name} onChange={e=>setEdited({...edited,name:e.target.value})}/></label><label>Description<textarea value={edited.description} onChange={e=>setEdited({...edited,description:e.target.value})}/></label></>:<label>Question<textarea value={edited.text} onChange={e=>setEdited({text:e.target.value})}/></label>}</details></>}
    {p.status!=='proposed'&&<span className="status">{p.status}{p.reused?' · existing question reused':''}</span>}
  </article>;
}

export function ExchangePanel({api,requests,bridge,setBridge,refresh,onImported,busy}){
  const [importing,setImporting]=useState(false),[text,setText]=useState(''),[report,setReport]=useState(null),[error,setError]=useState(''),[submitting,setSubmitting]=useState(false);
  const pending=requests.filter(r=>r.status!=='completed'),failed=requests.filter(r=>r.status==='failed');
  async function importResponses(){setSubmitting(true);setError('');setReport(null);try{const result=await api('bridge/import',JSON.parse(text));setReport(result);await onImported();if(bridge)setBridge(await api('bridge/requests/'+bridge.id));}catch(e){setError(e.message);}finally{setSubmitting(false);}}
  async function exportPending(){setError('');try{downloadJson(await api('bridge/export-pending'),'character-lab-pending.requests.json');}catch(e){setError(e.message);}}
  function openImport(){setText('');setReport(null);setError('');setImporting(true);}
  return <section className="work-panel exchange-panel"><div className="panel-title"><div><h2>Exchange mailbox</h2><p className="hint">{pending.length} pending · {requests.length-pending.length} completed{failed.length?` · ${failed.length} need attention`:''}</p></div><div className="actions"><button onClick={exportPending} disabled={!pending.length}><Download size={15}/> Export Pending</button><button className="primary" onClick={openImport}><Upload size={15}/> Import Responses</button><button onClick={refresh} disabled={busy}><RefreshCw size={15}/> Refresh results</button></div></div>
    <p className="reading-text">Queue several experiments, export one document, and ask ChatGPT to return a single response batch. Import it here; request IDs are matched automatically.</p>{error&&!importing&&<p role="alert" className="error">{error}</p>}
    <details className="exchange-history"><summary>Request history ({requests.length})</summary>{requests.map(r=><button key={r.id} className={'request-row '+(bridge?.id===r.id?'current':'')} onClick={()=>setBridge(r)}><span>{r.payload.operation.replaceAll('_',' ')}<small>{r.payload.question?.text||r.payload.inputs?.movie_titles?.join(', ')||r.payload.inputs?.character_names?.join(', ')||(r.payload.operation==='suggest_questions'?'Questions for selected characters':'New population candidates')}</small><code>{r.id}</code></span><span className={'status status-'+(r.status==='failed'?'failed':r.status==='completed'?'completed':'pending')}>{r.status}</span></button>)}</details>
    {bridge&&<div className="bridge"><div className="panel-title"><strong>{bridge.payload.operation.replaceAll('_',' ')} request</strong><span className={'status status-'+(bridge.status==='failed'?'failed':bridge.status==='completed'?'completed':'pending')}>{bridge.status}</span></div>{bridge.error&&<p className="error">{bridge.error}</p>}<code className="request-id">{bridge.id}</code><div className="actions"><button onClick={()=>downloadJson(bridge.payload,bridge.id+'.request.json')}><Download size={15}/> Export request</button><button onClick={openImport}><Upload size={15}/> Import response</button></div><details><summary>Inspect request JSON</summary><pre>{JSON.stringify(bridge.payload,null,2)}</pre></details></div>}
    {importing&&<div className="overlay" onClick={()=>setImporting(false)}><div className="dialog batch-dialog" role="dialog" aria-modal="true" aria-label="Import Responses" onClick={e=>e.stopPropagation()}><button className="close" aria-label="Close import dialog" onClick={()=>setImporting(false)}><X size={20}/></button><h2>Import Responses</h2><p>Choose one batch file or paste JSON. A single response still works. Each item is validated separately and matched by request ID.</p><label>Response JSON file<input type="file" accept=".json,application/json" onChange={async e=>{try{if(e.target.files[0])setText(await e.target.files[0].text());}catch(e){setError(e.message);}}}/></label><label>Response JSON<textarea className="json-input" placeholder='{"schema_version":1,"responses":[…]}' value={text} onChange={e=>setText(e.target.value)}/></label><button className="primary" disabled={submitting||!text.trim()} onClick={importResponses}>{submitting?'Importing…':'Validate & import'}</button>{error&&<p role="alert" className="error">{error}</p>}{report&&<div className="import-report" role="status"><h3>{report.imported} imported · {report.duplicates} already imported · {report.failed} failed</h3>{report.results.map((r,i)=><div className={'import-result '+r.status} key={i}><strong>Item {r.index+1}: {r.status==='duplicate'?'already imported':r.status}</strong><code>{r.request_id||'Missing request ID'}</code>{r.error&&<p>{r.error}</p>}</div>)}<p>Successful responses are saved. Correct failed items and import them again; completed items are safe to repeat.</p></div>}</div></div>}
  </section>;
}
