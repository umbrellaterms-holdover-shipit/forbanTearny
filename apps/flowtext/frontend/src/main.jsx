import React, { createContext, memo, useCallback, useContext, useEffect, useMemo, useRef, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { ReactFlow, Background, Controls, MiniMap, Handle, Position, addEdge, useEdgesState, useNodesState, MarkerType } from '@xyflow/react';
import '@xyflow/react/dist/style.css';
import { Braces, Code2, Copy, Database, Download, FilePenLine, Play, Plus, Save, Trash2, X, LoaderCircle, CheckCircle2, AlertCircle, Network } from 'lucide-react';
import './styles.css';

const api = async (path, options = {}) => {
  const res = await fetch(path, { headers: { 'Content-Type': 'application/json' }, ...options });
  const body = await res.json().catch(() => ({}));
  if (!res.ok) throw new Error(body.error || `${res.status} ${res.statusText}`);
  return body;
};
const uid = () => crypto.randomUUID();
const esc = (v = '') => String(v).replaceAll('&', '&amp;').replaceAll('"', '&quot;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('\n', '&#10;').replaceAll('\r', '&#13;').replaceAll('\t', '&#9;');
const RegistryContext = createContext([]);
const RunningContext = createContext(false);
const ReadOnlyContext = createContext(false);
const interfacePattern = /^[A-Za-z_][A-Za-z0-9_-]*$/;
const publicInterface = node => {
  const name = node?.data?.interface;
  if (!interfacePattern.test(name || '')) throw new Error(`${node?.type || 'boundary'} node ${node?.id || '(unknown)'} has an invalid or missing public interface ID`);
  return name;
};
function ports(items = [], fallback) { return [...items.filter(x => x?.name?.trim()), { id: `blank-${fallback}`, name: '' }]; }
const Field = ({ value, placeholder, onChange }) => <input className="port-input nodrag" value={value} placeholder={placeholder} onChange={e => onChange(e.target.value)} />;

function EndpointCombobox({ value, onChange }) {
  const registry = useContext(RegistryContext);
  const [open, setOpen] = useState(false);
  const matches = registry.filter(item => `${item.name} ${item.endpoint}`.toLowerCase().includes((value || '').toLowerCase()));
  const listId = React.useId();
  return <div className="combobox nodrag"><div className="combobox-control">
    <input role="combobox" aria-label="Transformation endpoint" aria-expanded={open} aria-controls={listId} value={value || ''} placeholder="/transform/..." onFocus={() => setOpen(true)} onBlur={() => setTimeout(() => setOpen(false), 120)} onChange={e => { onChange(e.target.value); setOpen(true); }} onKeyDown={e => { if (e.key === 'Escape') setOpen(false); }} />
    <button type="button" aria-label="Show registered endpoints" onMouseDown={e => e.preventDefault()} onClick={() => setOpen(v => !v)}>⌄</button>
  </div>{open && <div className="combobox-menu" id={listId} role="listbox">{matches.length ? matches.map(item => <button type="button" role="option" aria-selected={item.endpoint === value} key={item.endpoint} onMouseDown={e => e.preventDefault()} onClick={() => { onChange(item.endpoint); setOpen(false); }}><strong>{item.name}</strong><span>{item.endpoint}</span></button>) : <div className="combobox-empty">Custom endpoint — keep typing</div>}</div>}</div>;
}
function NodeFrame({ children, className, state }) {
  const running = useContext(RunningContext);
  const readOnly = useContext(ReadOnlyContext);
  return <fieldset disabled={running || readOnly} className={`node ${className}`}>
    {state && <div className={`node-run-state ${state}`}>{state === 'running' && <LoaderCircle className="spin" size={12}/>} {state}</div>}{children}
  </fieldset>;
}
const TransformNode = memo(({ id, data }) => {
  const ins = ports(data.inputs, 'in'), outs = ports(data.outputs, 'out');
  const updatePort = (side, index, name) => {
    const current = (data[side] || []).filter(x => x.name?.trim());
    if (index < current.length) current[index] = { ...current[index], name };
    else if (name.trim()) current.push({ id: uid(), name });
    data.update(id, { [side]: current.filter(x => x.name.trim()) });
  };
  return <NodeFrame className="transform-node" state={data.runStatus}>
    <div className="node-kicker">TRANSFORMATION</div>
    <input className="node-title nodrag" value={data.label || ''} onChange={e => data.update(id, { label: e.target.value })} />
    <label className="endpoint-label">Endpoint</label><EndpointCombobox value={data.endpoint || ''} onChange={endpoint => data.selectEndpoint(id, endpoint)} />
    <div className="ports"><div>{ins.map((p, i) => <div className="port-row in" key={p.id}><Handle type="target" position={Position.Left} id={p.name || p.id} /><Field value={p.name} placeholder="new input" onChange={v => updatePort('inputs', i, v)} /></div>)}</div><div>{outs.map((p, i) => <div className="port-row out" key={p.id}><Field value={p.name} placeholder="new output" onChange={v => updatePort('outputs', i, v)} /><Handle type="source" position={Position.Right} id={p.name || p.id} /></div>)}</div></div>
    {data.lastOutputs && <div className="result-chip">Last run · {Object.keys(data.lastOutputs).length} outputs</div>}
  </NodeFrame>;
});
const DagNode = memo(({ id, data }) => <NodeFrame className="dag-node" state={data.runStatus}>
  <div className="node-kicker"><Network size={12}/> NESTED DAG</div>
  <input className="node-title nodrag" value={data.label || ''} onChange={e => data.update(id, { label: e.target.value })} />
  <label className="endpoint-label">Permanent DAG ID</label>
  <div className="dag-reference nodrag"><input value={data.dagId || ''} placeholder="Paste a saved DAG ID" onChange={e => data.update(id, { dagId: e.target.value, inputs: [], outputs: [], dagError: '' })}/><button onClick={() => data.resolveDag(id, data.dagId)}>Resolve</button></div>
  {data.dagError && <div className="dag-error">{data.dagError}</div>}
  <div className="ports"><div>{(data.inputs || []).map(p => <div className="port-row in" key={p.id}><Handle type="target" position={Position.Left} id={p.name}/><span>{p.name}</span></div>)}</div><div>{(data.outputs || []).map(p => <div className="port-row out" key={p.id}><span>{p.name}</span><Handle type="source" position={Position.Right} id={p.name}/></div>)}</div></div>
  <button className="open-dag nodrag" disabled={!data.dagId || !!data.dagError} onClick={() => data.openDag(data.dagId, data.label)}>Open DAG</button>
</NodeFrame>);
const InputNode = memo(({ id, data }) => <NodeFrame className="io-node input-node" state={data.runStatus}>
  <div className="node-kicker">INPUT</div><input className="node-title nodrag" value={data.label || ''} onChange={e => data.update(id, { label: e.target.value })} />
  <label className="endpoint-label">Public interface ID</label><Field value={data.interface || ''} placeholder="input_name" onChange={interfaceName => data.update(id, { interface: interfaceName })} />
  <label className="endpoint-label">Internal output field</label>
  <Field value={data.field || ''} placeholder="field name" onChange={field => data.update(id, { field })} />
  <textarea className="nodrag" value={data.value || ''} placeholder="Enter data…" onChange={e => data.update(id, { value: e.target.value })} />
  <label className="persist"><input className="nodrag" type="checkbox" checked={!!data.persist} onChange={e => data.update(id, { persist: e.target.checked })} /> Persist after run</label>
  <Handle type="source" position={Position.Right} id={data.field || 'value'} />
</NodeFrame>);
const OutputNode = memo(({ id, data }) => <NodeFrame className="io-node output-node" state={data.runStatus}>
  <div className="node-kicker">OUTPUT</div><input className="node-title nodrag" value={data.label || ''} onChange={e => data.update(id, { label: e.target.value })} />
  <label className="endpoint-label">Public interface ID</label><Field value={data.interface || ''} placeholder="output_name" onChange={interfaceName => data.update(id, { interface: interfaceName })} />
  <div className="output-box">{data.value || <span>Run the graph to see output.</span>}</div>
  <button className="copy nodrag" onClick={() => navigator.clipboard.writeText(data.value || '')}><Copy size={14}/> Copy</button>
  <Handle type="target" position={Position.Left} id="value" />
</NodeFrame>);
const nodeTypes = { transform: TransformNode, dag: DagNode, input: InputNode, output: OutputNode };
const defaultEdge = { type: 'smoothstep', markerEnd: { type: MarkerType.ArrowClosed }, style: { strokeWidth: 2 }, interactionWidth: 24 };

function toXml(nodes, edges, dagId = '') {
  return `<flow dagId="${esc(dagId)}">\n  <nodes>\n${nodes.map(n => `    <node id="${esc(n.id)}" type="${esc(n.type)}" x="${n.position.x}" y="${n.position.y}" label="${esc(n.data.label)}" interface="${esc(n.data.interface)}" endpoint="${esc(n.data.endpoint)}" dagId="${esc(n.data.dagId)}" field="${esc(n.data.field)}" value="${esc(n.data.value)}" persist="${!!n.data.persist}">\n      <inputs>${(n.data.inputs || []).map(p => `<port id="${esc(p.id)}" name="${esc(p.name)}"/>`).join('')}</inputs>\n      <outputs>${(n.data.outputs || []).map(p => `<port id="${esc(p.id)}" name="${esc(p.name)}"/>`).join('')}</outputs>\n    </node>`).join('\n')}\n  </nodes>\n  <edges>\n${edges.map(e => `    <edge id="${esc(e.id)}" source="${esc(e.source)}" sourceHandle="${esc(e.sourceHandle)}" target="${esc(e.target)}" targetHandle="${esc(e.targetHandle)}" text="${esc(e.data?.text || e.label || '')}"/>`).join('\n')}\n  </edges>\n</flow>`;
}
function fromXml(text) {
  const doc = new DOMParser().parseFromString(text, 'application/xml');
  if (doc.querySelector('parsererror')) throw new Error('XML is not valid yet.');
  const nodes = [...doc.querySelectorAll('nodes > node')].map(el => ({
    id: el.getAttribute('id') || uid(), type: el.getAttribute('type') || 'transform', position: { x: +(el.getAttribute('x') || 0), y: +(el.getAttribute('y') || 0) },
    data: { label: el.getAttribute('label') || '', interface: el.getAttribute('interface') || '', endpoint: el.getAttribute('endpoint') || '', dagId: el.getAttribute('dagId') || '', field: el.getAttribute('field') || 'value', value: el.getAttribute('value') || '', persist: el.getAttribute('persist') === 'true', inputs: [...el.querySelectorAll('inputs > port')].map(p => ({ id: p.getAttribute('id') || uid(), name: p.getAttribute('name') || '' })), outputs: [...el.querySelectorAll('outputs > port')].map(p => ({ id: p.getAttribute('id') || uid(), name: p.getAttribute('name') || '' })) }
  }));
  const edges = [...doc.querySelectorAll('edges > edge')].map(el => ({ ...defaultEdge, id: el.getAttribute('id') || uid(), source: el.getAttribute('source'), target: el.getAttribute('target'), sourceHandle: el.getAttribute('sourceHandle'), targetHandle: el.getAttribute('targetHandle'), label: el.getAttribute('text') || '', data: { text: el.getAttribute('text') || '' } }));
  return { dagId: doc.documentElement.getAttribute('dagId') || '', nodes, edges };
}
function Registry({ items, setItems, close }) {
  const change = (i, patch) => setItems(items.map((x, j) => j === i ? { ...x, ...patch } : x));
  const save = async () => { await api('/api/registry', { method: 'PUT', body: JSON.stringify(items) }); close(); };
  return <div className="registry-page"><header><div><div className="eyebrow">FLOWTEXT</div><h1>Endpoint registry</h1></div><button className="icon-btn" onClick={close}><X /></button></header>
    <main><p className="registry-intro">Define the named fields each Flask transformation accepts and returns. Nodes use these definitions as their starting handles.</p>
      {items.map((item, i) => <section className="registry-card" key={`${item.endpoint}-${i}`}>
        <div className="registry-heading"><input value={item.name} onChange={e => change(i, { name: e.target.value })}/><button className="danger" onClick={() => setItems(items.filter((_, j) => i !== j))}><Trash2 size={16}/></button></div>
        <label>Flask endpoint<input value={item.endpoint} onChange={e => change(i, { endpoint: e.target.value })}/></label>
        <div className="registry-grid"><label>Expected inputs<input value={(item.inputs || []).join(', ')} onChange={e => change(i, { inputs: e.target.value.split(',').map(x => x.trim()).filter(Boolean) })}/></label><label>Expected outputs<input value={(item.outputs || []).join(', ')} onChange={e => change(i, { outputs: e.target.value.split(',').map(x => x.trim()).filter(Boolean) })}/></label></div>
      </section>)}
      <button className="secondary" onClick={() => setItems([...items, { name: 'New endpoint', endpoint: '/transform/custom', inputs: [], outputs: [] }])}><Plus size={16}/> Add endpoint</button>
    </main><footer><button className="secondary" onClick={close}>Cancel</button><button className="primary" onClick={save}><Save size={16}/> Save registry</button></footer></div>;
}
function DagLibrary({ currentDagId, openDag, onDeleted, close }) {
  const [items, setItems] = useState([]), [error, setError] = useState('');
  const refresh = useCallback(() => api('/api/dags').then(setItems).catch(e => setError(e.message)), []);
  useEffect(() => { refresh(); }, [refresh]);
  const rename = async (item, name) => {
    const trimmed = name.trim();
    if (!trimmed || trimmed === item.name) return refresh();
    try { await api(`/api/dags/${encodeURIComponent(item.dagId)}`, { method: 'PATCH', body: JSON.stringify({ name: trimmed }) }); refresh(); } catch (e) { setError(e.message); }
  };
  const remove = async item => {
    if (!window.confirm(`Delete “${item.name}” (${item.dagId})? DAGs that reference it will stop working.`)) return;
    try { await api(`/api/dags/${encodeURIComponent(item.dagId)}`, { method: 'DELETE' }); onDeleted(item.dagId); refresh(); } catch (e) { setError(e.message); }
  };
  return <div className="registry-page dag-library"><header><div><div className="eyebrow">FLOWTEXT</div><h1>Saved DAGs</h1></div><button className="icon-btn" aria-label="Close DAG library" onClick={close}><X /></button></header>
    <main><p className="registry-intro">Open, name, and manage reusable DAGs. References use the permanent ID shown on each card.</p>{error && <div className="dag-error">{error}</div>}
      <div className="dag-grid">{items.map(item => <section className={`registry-card ${item.dagId === currentDagId ? 'current' : ''}`} key={item.dagId}>
        <div className="dag-card-heading"><input aria-label={`Name for DAG ${item.dagId}`} defaultValue={item.name} onBlur={e => rename(item, e.target.value)} onKeyDown={e => { if (e.key === 'Enter') e.currentTarget.blur(); }}/><code>{item.dagId}</code></div>
        <p>{item.nodeCount} nodes</p><div className="dag-interface"><span>IN · {item.inputs.join(', ') || 'none'}</span><span>OUT · {item.outputs.join(', ') || 'none'}</span></div>
        <footer><button className="primary" onClick={() => openDag(item.dagId, 'runner')}><Play size={15}/> Open / Run</button><button className="secondary" onClick={() => openDag(item.dagId, 'editor')}><FilePenLine size={15}/> Edit Graph</button><button className="danger" aria-label={`Delete ${item.name}`} onClick={() => remove(item)}><Trash2 size={15}/></button></footer>
      </section>)}</div>{!items.length && !error && <p className="registry-intro">No saved DAGs yet.</p>}
    </main></div>;
}
function EdgeModal({ edge, nodes, close }) {
  const dialog = useRef(null);
  const source = nodes.find(n => n.id === edge.source), target = nodes.find(n => n.id === edge.target);
  const hasRunText = Object.hasOwn(edge.data || {}, 'runText');
  const text = hasRunText ? edge.data.runText : source?.data.lastOutputs?.[edge.sourceHandle] ?? edge.data?.text;
  useEffect(() => {
    const previous = document.activeElement;
    dialog.current.showModal();
    return () => previous?.focus();
  }, []);
  return <dialog ref={dialog} aria-labelledby="edge-modal-title" className="edge-modal" onCancel={close} onClick={e => { if (e.target === dialog.current) close(); }}>
    <div className="modal-content"><header><h2 id="edge-modal-title">Edge text</h2><button className="icon-btn" aria-label="Close edge text" onClick={close}><X size={20}/></button></header>
      <p>{source?.data.label || edge.source} · {edge.sourceHandle || 'output'} → {target?.data.label || edge.target} · {edge.targetHandle || 'input'}</p>
      <pre tabIndex={0}>{text == null ? <span>No text transferred in this run yet.</span> : text === '' ? <span>Empty text value.</span> : text}</pre>
      <footer><button className="secondary" disabled={text == null} onClick={() => navigator.clipboard.writeText(text)}><Copy size={15}/> Copy text</button><button className="primary" onClick={close}>Close</button></footer>
    </div></dialog>;
}
function DslModal({ close, apply }) {
  const dialog = useRef(null);
  const [source, setSource] = useState(''), [error, setError] = useState(''), [submitting, setSubmitting] = useState(false);
  useEffect(() => {
    const previous = document.activeElement;
    dialog.current.showModal();
    return () => previous?.focus();
  }, []);
  const submit = async event => {
    event.preventDefault();
    if (!source.trim() || submitting) return;
    setSubmitting(true); setError('');
    try {
      const result = await api('/api/dsl/compile', { method: 'POST', body: JSON.stringify({ source }) });
      apply(result.xml, result.graph);
      close();
    } catch (e) { setError(e.message); setSubmitting(false); }
  };
  return <dialog ref={dialog} aria-labelledby="dsl-modal-title" className="dsl-modal" onCancel={close} onClick={e => { if (e.target === dialog.current && !submitting) close(); }}>
    <form className="modal-content" onSubmit={submit}>
      <header><div><div className="eyebrow">FLOWTEXT DSL</div><h2 id="dsl-modal-title">Generate graph from DSL</h2></div><button type="button" className="icon-btn" aria-label="Close DSL editor" disabled={submitting} onClick={close}><X size={20}/></button></header>
      <p>Enter a complete DSL program. Compiling replaces the current graph and its XML; it does not save automatically.</p>
      <textarea autoFocus spellCheck="false" aria-label="FlowText DSL source" placeholder={'input path\nread = transform "Workspace READ"\npath -> read.path\nread.text -> output result'} value={source} onChange={e => setSource(e.target.value)} />
      {error && <div className="dsl-error" role="alert"><AlertCircle size={15}/><span>{error}</span></div>}
      <footer><button type="button" className="secondary" disabled={submitting} onClick={close}>Cancel</button><button type="submit" className="primary" disabled={!source.trim() || submitting}>{submitting ? <LoaderCircle className="spin" size={16}/> : <Code2 size={16}/>} {submitting ? 'Compiling…' : 'Compile and replace'}</button></footer>
    </form>
  </dialog>;
}
function WorkspacePatchModal({ close }) {
  const dialog = useRef(null);
  const [patch, setPatch] = useState(''), [revision, setRevision] = useState(''), [files, setFiles] = useState([]);
  const [error, setError] = useState(''), [submitting, setSubmitting] = useState(false), [loading, setLoading] = useState(true);
  useEffect(() => {
    const previous = document.activeElement;
    dialog.current.showModal();
    api('/api/workspace').then(result => { setRevision(result.revision); setFiles(result.files); }).catch(e => setError(e.message)).finally(() => setLoading(false));
    return () => previous?.focus();
  }, []);
  const submit = async event => {
    event.preventDefault();
    if (!patch.trim() || !revision || submitting) return;
    setSubmitting(true); setError('');
    try {
      const result = await api('/api/workspace/patch', { method: 'POST', body: JSON.stringify({ patch, base: revision }) });
      setRevision(result.revision); setPatch('');
      const state = await api('/api/workspace'); setFiles(state.files);
    } catch (e) { setError(e.message); } finally { setSubmitting(false); }
  };
  return <dialog ref={dialog} aria-labelledby="workspace-patch-title" className="dsl-modal workspace-patch-modal" onCancel={close} onClick={e => { if (e.target === dialog.current && !submitting) close(); }}>
    <form className="modal-content" onSubmit={submit}>
      <header><div><div className="eyebrow">EXTERNAL WORKSPACE EDIT</div><h2 id="workspace-patch-title">Apply exact unified diff</h2></div><button type="button" className="icon-btn" aria-label="Close workspace patch editor" disabled={submitting} onClick={close}><X size={20}/></button></header>
      <p>The patch is applied only if every hunk matches exactly and the workspace revision is unchanged.</p>
      <div className="workspace-revision"><span>BASE REVISION</span><code>{loading ? 'Loading…' : revision || 'Unavailable'}</code><span>{files.length} entries</span></div>
      <textarea autoFocus={!loading} spellCheck="false" aria-label="Unified diff" placeholder={'--- routes/r003/status.txt\n+++ routes/r003/status.txt\n@@ -1,1 +1,1 @@\n-ACTIVE\n+KILLED'} value={patch} onChange={e => setPatch(e.target.value)} />
      {error && <div className="dsl-error" role="alert"><AlertCircle size={15}/><span>{error}</span></div>}
      <footer><button type="button" className="secondary" disabled={submitting} onClick={close}>Close</button><button type="submit" className="primary" disabled={!patch.trim() || !revision || loading || submitting}>{submitting ? <LoaderCircle className="spin" size={16}/> : <FilePenLine size={16}/>} {submitting ? 'Applying…' : 'Apply exact patch'}</button></footer>
    </form>
  </dialog>;
}
function OutputDetailModal({ node, close }) {
  const dialog = useRef(null);
  useEffect(() => { dialog.current.showModal(); }, []);
  return <dialog ref={dialog} className="edge-modal output-detail-modal" aria-labelledby="output-detail-title" onCancel={close} onClick={e => { if (e.target === dialog.current) close(); }}>
    <div className="modal-content"><header><h2 id="output-detail-title">{node.data.label || node.id}</h2><button className="icon-btn" aria-label="Close output" onClick={close}><X size={20}/></button></header>
      <pre>{node.data.value || <span>No output yet.</span>}</pre>
      <footer><button className="secondary" disabled={!node.data.value} onClick={() => navigator.clipboard.writeText(node.data.value || '')}><Copy size={15}/> Copy</button><button className="primary" onClick={close}>Close</button></footer>
    </div>
  </dialog>;
}
function RunnerView({ dagId, dagName, nodes, edges, displayNodes, displayEdges, nodeTypes, nodeStates, runState, runMessage, elapsed, completed, runLog, xml, isRunning, canExport, onExport, onRun, onEdit, onDags, onWorkspace, onDsl, onWorkspacePatch, onInput, onEdge }) {
  const [tab, setTab] = useState('log'), [expanded, setExpanded] = useState(null), [workspace, setWorkspace] = useState(null);
  const inputs = nodes.filter(n => n.type === 'input'), outputs = nodes.filter(n => n.type === 'output');
  useEffect(() => {
    if (tab === 'files' && workspace == null) api('/api/workspace').then(setWorkspace).catch(e => setWorkspace({ error: e.message, files: [] }));
  }, [tab, workspace]);
  return <div className="app-shell runner-shell">
    <header className="topbar runner-topbar"><div className="brand"><div className="brand-mark"><Braces size={20}/></div><div><strong>FlowText</strong><span>Runnable DAG</span></div></div><div className="runner-title"><strong>{dagName}</strong><span>{dagId ? `DAG ${dagId}` : 'UNSAVED DAG'}</span></div><div className="actions"><button className="secondary" onClick={onDags}><Network size={16}/> Saved DAGs</button><button className="secondary" onClick={onWorkspace}><Database size={16}/> Workspace</button><button className="secondary" disabled={isRunning} onClick={onEdit}><FilePenLine size={16}/> Edit Graph</button><button className="secondary export-run" disabled={!canExport || isRunning} onClick={onExport}><Download size={16}/> Export last run as XML</button><button className="primary" disabled={isRunning || !nodes.length} onClick={onRun}>{isRunning ? <LoaderCircle className="spin" size={16}/> : <Play size={16} fill="currentColor"/>}{isRunning ? 'Running…' : 'Run DAG'}</button></div></header>
    <main className="runner-layout">
      <aside className="runner-panel input-panel"><div className="runner-panel-heading"><div><h2>Inputs</h2><p>{inputs.length} exposed inputs</p></div><span className="ready-dot">● Ready</span></div><div className="runner-panel-scroll">
        {inputs.map(node => <label className="runner-field" key={node.id}><strong>{node.data.label || node.id}</strong><span>Field: {node.data.field || 'value'}</span><textarea disabled={isRunning} value={node.data.value || ''} placeholder="Enter input…" onChange={e => onInput(node.id, { value: e.target.value })}/>{node.data.persist && <small>Persistent input</small>}</label>)}
        {!inputs.length && <div className="empty-state">This DAG has no exposed inputs.</div>}
      </div></aside>
      <section className="execution-column"><div className="execution-card"><div className="execution-heading"><div><h2>Graph Execution</h2><p>Live execution monitor</p></div>{runState !== 'idle' && <span className={`execution-state ${runState}`}>{isRunning && <LoaderCircle className="spin" size={14}/>} {runMessage} · {elapsed}s</span>}</div><div className="runner-canvas">
        <ReadOnlyContext.Provider value><RunningContext.Provider value={isRunning}><ReactFlow nodes={displayNodes} edges={displayEdges} nodeTypes={nodeTypes} nodesDraggable={false} nodesConnectable={false} elementsSelectable onEdgeClick={(_, edge) => onEdge(edge.id)} fitView minZoom={0.0001}><Background color="#29334a" gap={24} size={1}/><Controls showInteractive={false}/><MiniMap pannable zoomable ariaLabel="Execution graph minimap" nodeColor={n => n.type === 'dag' ? '#39a9c9' : n.type === 'transform' ? '#7765e3' : n.type === 'input' ? '#3fb58f' : '#e9904b'} maskColor="rgba(8,12,22,.72)"/></ReactFlow></RunningContext.Provider></ReadOnlyContext.Provider>
        {runState !== 'idle' && <div className={`runner-progress ${runState}`}><span>{completed} / {Object.keys(nodeStates).length} nodes</span><progress value={completed} max={Object.keys(nodeStates).length || 1}/></div>}
      </div></div>
      <div className="utility-card"><nav>{[['log','Run Log'],['xml','XML'],['dsl','DSL'],['files','Files']].map(([id,label]) => <button className={tab === id ? 'active' : ''} key={id} onClick={() => setTab(id)}>{label}</button>)}</nav><div className="utility-content">
        {tab === 'log' && <pre>{runLog.length ? runLog.join('\n') : 'Run the DAG to see execution events.'}</pre>}
        {tab === 'xml' && <pre>{xml}</pre>}
        {tab === 'dsl' && <div className="utility-empty"><Code2 size={24}/><strong>FlowText DSL</strong><span>Compile a compact DSL program into this graph.</span><button className="secondary" disabled={isRunning} onClick={onDsl}>Open DSL editor</button></div>}
        {tab === 'files' && <div className="files-utility"><div><strong>Deterministic workspace</strong><button className="secondary" onClick={onWorkspacePatch}>Apply patch</button></div>{workspace?.error ? <span className="dsl-error">{workspace.error}</span> : workspace ? <ul>{workspace.files.map(path => <li key={path}>{path}</li>)}</ul> : <span>Loading workspace…</span>}</div>}
      </div></div></section>
      <aside className="runner-panel output-panel"><div className="runner-panel-heading"><div><h2>Outputs</h2><p>{outputs.length} exposed outputs</p></div>{runState === 'complete' && <span className="ready-dot">● Complete</span>}</div><div className="runner-panel-scroll">
        {outputs.map(node => <article className="runner-output" key={node.id}><header><strong>{node.data.label || node.id}</strong><button aria-label={`Copy ${node.data.label || node.id}`} disabled={!node.data.value} onClick={() => navigator.clipboard.writeText(node.data.value || '')}><Copy size={14}/></button></header><pre>{node.data.value || <span>Waiting for output…</span>}</pre>{node.data.value && <button className="view-full" onClick={() => setExpanded(node)}>View full →</button>}</article>)}
        {!outputs.length && <div className="empty-state">This DAG has no exposed outputs.</div>}
      </div></aside>
    </main>{expanded && <OutputDetailModal node={expanded} close={() => setExpanded(null)}/>}</div>;
}
function WorkspacePage({ close, openDags, applyGraph, openPatch }) {
  const [state, setState] = useState(null), [selected, setSelected] = useState(''), [fileText, setFileText] = useState('');
  const [source, setSource] = useState(''), [compiled, setCompiled] = useState(null), [error, setError] = useState(''), [busy, setBusy] = useState(false);
  const refresh = useCallback(() => api('/api/workspace').then(setState).catch(e => setError(e.message)), []);
  useEffect(() => { refresh(); }, [refresh]);
  const openFile = async path => {
    if (path.endsWith('/')) return;
    setSelected(path); setFileText('Loading…');
    try { const result = await api('/transform/workspace-read', { method: 'POST', body: JSON.stringify({ inputs: { path } }) }); setFileText(result.outputs.text); } catch (e) { setFileText(`ERROR: ${e.message}`); }
  };
  const compile = async () => {
    if (!source.trim()) return;
    setBusy(true); setError('');
    try { setCompiled(await api('/api/dsl/compile', { method: 'POST', body: JSON.stringify({ source }) })); } catch (e) { setError(e.message); } finally { setBusy(false); }
  };
  return <div className="workspace-page"><header className="topbar"><div className="brand"><div className="brand-mark"><Braces size={20}/></div><div><strong>FlowText</strong><span>Programming workspace</span></div></div><div className="workspace-page-title"><strong>Workspace & DSL</strong><span>Files, compiler output, and exact patches</span></div><div className="actions"><button className="secondary" onClick={openDags}><Network size={16}/> Saved DAGs</button><button className="secondary" onClick={close}><Play size={16}/> Runner</button><button className="secondary" onClick={openPatch}><FilePenLine size={16}/> Apply Patch</button></div></header>
    <main className="programming-grid"><aside className="program-files"><header><div><strong>Workspace Files</strong><span>{state?.files?.length || 0} entries</span></div><button onClick={refresh}>↻</button></header><ul>{state?.files?.map(path => <li key={path}><button className={selected === path ? 'active' : ''} onClick={() => openFile(path)}>{path.endsWith('/') ? '▸ ' : '▤ '}{path}</button></li>)}</ul><div className="revision-chip">REV {state?.revision?.slice(0,12) || 'loading'}</div></aside>
      <section className="program-editor"><header><div><strong>FlowText DSL</strong><span>Compile without saving</span></div><button className="primary" disabled={!source.trim() || busy} onClick={compile}>{busy ? <LoaderCircle className="spin" size={15}/> : <Code2 size={15}/>} Compile</button></header><textarea spellCheck="false" placeholder={'graph "Workspace Reader"\ninput path\nread = transform "Workspace READ"\npath -> read.path\nread.text -> output result'} value={source} onChange={e => setSource(e.target.value)}/>{error && <div className="dsl-error"><AlertCircle size={14}/>{error}</div>}</section>
      <aside className="compiled-preview"><header><div><strong>Compiled Graph</strong><span>{compiled ? `${compiled.graph.nodes.length} nodes · ${compiled.graph.edges.length} edges` : 'Waiting for DSL'}</span></div>{compiled && <button className="primary" onClick={() => applyGraph(compiled)}>Open in Editor</button>}</header><div className="preview-body">{compiled ? <><div className="preview-stats"><span><b>{compiled.graph.nodes.length}</b> Nodes</span><span><b>{compiled.graph.edges.length}</b> Edges</span><span><b>{compiled.graph.nodes.filter(n => n.type === 'input').length}</b> Inputs</span><span><b>{compiled.graph.nodes.filter(n => n.type === 'output').length}</b> Outputs</span></div><ul>{compiled.graph.nodes.slice(0,18).map(n => <li key={n.id}><span className={`node-type ${n.type}`}>{n.type}</span>{n.data.label || n.id}</li>)}</ul></> : <div className="utility-empty"><Network size={28}/><strong>Compiled preview</strong><span>Write DSL and compile to inspect its interface.</span></div>}</div></aside>
      <section className="program-bottom"><nav><button className={!selected ? 'active' : ''} onClick={() => setSelected('')}>Generated XML</button>{selected && <button className="active">{selected}</button>}</nav><pre>{selected ? fileText : compiled?.xml || 'Compiled XML will appear here.'}</pre></section>
    </main></div>;
}
function App() {
  const [nodes, setNodes, onNodesChange] = useNodesState([]);
  const [edges, setEdges, onEdgesChange] = useEdgesState([]);
  const [registry, setRegistry] = useState([]), registryRef = useRef([]);
  const [registryOpen, setRegistryOpen] = useState(false), [dagLibraryOpen, setDagLibraryOpen] = useState(false), [xmlOpen, setXmlOpen] = useState(true);
  const [xml, setXml] = useState('<flow/>'), [xmlError, setXmlError] = useState('');
  const [status, setStatus] = useState('Loading…'), xmlEditing = useRef(false);
  const [selectedEdgeId, setSelectedEdgeId] = useState(null), [dslOpen, setDslOpen] = useState(false), [workspacePatchOpen, setWorkspacePatchOpen] = useState(false);
  const [lastRun, setLastRun] = useState(null);
  const [dagId, setDagId] = useState(''), [dagName, setDagName] = useState('Untitled DAG'), [breadcrumbs, setBreadcrumbs] = useState([]);
  const graphRef = useRef({ dagId: '', nodes: [], edges: [] });
  const [runState, setRunState] = useState('idle'), [runMessage, setRunMessage] = useState('');
  const [viewMode, setViewMode] = useState('runner'), [runLog, setRunLog] = useState([]);
  const [nodeStates, setNodeStates] = useState({}), [elapsed, setElapsed] = useState(0);
  const runningRef = useRef(false), isRunning = runState === 'running';
  useEffect(() => {
    if (!isRunning) return;
    const start = Date.now(), timer = setInterval(() => setElapsed(Math.floor((Date.now() - start) / 1000)), 1000);
    return () => clearInterval(timer);
  }, [isRunning]);
  const displayNodes = useMemo(() => nodes.map(n => ({ ...n, className: nodeStates[n.id] ? `run-node-${nodeStates[n.id]}` : '', data: { ...n.data, runStatus: nodeStates[n.id] } })), [nodes, nodeStates]);
  const displayEdges = useMemo(() => edges.map(e => ({ ...e, animated: isRunning && nodeStates[e.target] === 'running', className: isRunning && nodeStates[e.target] === 'running' ? 'run-edge-active' : '' })), [edges, nodeStates, isRunning]);
  const selectedEdge = edges.find(e => e.id === selectedEdgeId);
  const completed = Object.values(nodeStates).filter(s => s === 'complete' || s === 'skipped').length;
  const update = useCallback((id, patch) => { if (!runningRef.current) setNodes(ns => ns.map(n => n.id === id ? { ...n, data: { ...n.data, ...patch } } : n)); }, [setNodes]);
  const selectEndpoint = useCallback((id, endpoint) => setNodes(ns => ns.map(n => {
    if (n.id !== id || runningRef.current) return n;
    const found = registryRef.current.find(r => r.endpoint === endpoint);
    return { ...n, data: { ...n.data, endpoint, ...(found ? { inputs: found.inputs.map(name => ({ id: uid(), name })), outputs: found.outputs.map(name => ({ id: uid(), name })) } : {}) } };
  })), [setNodes]);
  const resolveDag = useCallback(async (id, referencedId) => {
    try {
      const graph = await api(`/api/dags/${encodeURIComponent((referencedId || '').trim())}`);
      const inputs = graph.nodes.filter(n => n.type === 'input').map(n => ({ id: uid(), name: publicInterface(n) }));
      const outputs = graph.nodes.filter(n => n.type === 'output').map(n => ({ id: uid(), name: publicInterface(n) }));
      setNodes(ns => ns.map(n => n.id === id ? { ...n, data: { ...n.data, inputs, outputs, dagError: '' } } : n));
      setStatus(`Resolved DAG ${referencedId}`);
    } catch (e) { setNodes(ns => ns.map(n => n.id === id ? { ...n, data: { ...n.data, dagError: e.message } } : n)); }
  }, [setNodes]);
  const openDag = useCallback(async (referencedId, label) => {
    try {
      const graph = await api(`/api/dags/${encodeURIComponent(referencedId)}`);
      const parent = graphRef.current;
      setBreadcrumbs(items => [...items, { ...parent, label: items.length ? items.at(-1).childLabel : parent.name, childLabel: label || graph.name || referencedId }]);
      setDagId(graph.dagId || referencedId); setDagName(graph.name || `DAG ${referencedId}`); setNodes(hydrate(graph.nodes)); setEdges(graph.edges.map(e => ({ ...defaultEdge, ...e })));
      setNodeStates({}); setRunState('idle'); setStatus(`Opened DAG ${referencedId}`);
    } catch (e) { setStatus(e.message); }
  }, []);
  const hydrate = useCallback(ns => ns.map(n => ({ ...n, data: { ...n.data, update, selectEndpoint, resolveDag, openDag } })), [update, selectEndpoint, resolveDag, openDag]);
  const returnTo = index => {
    const target = breadcrumbs[index];
    setNodes(hydrate(target.nodes)); setEdges(target.edges); setDagId(target.dagId); setDagName(target.name || target.label);
    setBreadcrumbs(items => items.slice(0, index)); setNodeStates({}); setRunState('idle');
  };
  const openFromLibrary = async (referencedId, mode = 'runner') => {
    try { const graph = await api(`/api/dags/${encodeURIComponent(referencedId)}`); setDagId(graph.dagId || referencedId); setDagName(graph.name || `DAG ${referencedId}`); setNodes(hydrate(graph.nodes)); setEdges(graph.edges.map(e => ({ ...defaultEdge, ...e }))); setBreadcrumbs([]); setNodeStates({}); setRunState('idle'); setRunLog([]); setViewMode(mode); setDagLibraryOpen(false); setStatus(`Opened DAG ${referencedId}`); } catch (e) { setStatus(e.message); }
  };
  useEffect(() => { Promise.all([api('/api/graph'), api('/api/registry')]).then(([g, r]) => { registryRef.current = r; setRegistry(r); setDagId(g.dagId || ''); setDagName(g.name || (g.dagId ? `DAG ${g.dagId}` : 'Untitled DAG')); setNodes(hydrate(g.nodes)); setEdges(g.edges.map(e => ({ ...defaultEdge, ...e }))); setStatus('Ready'); }).catch(e => setStatus(e.message)); }, []);
  useEffect(() => { if (!xmlEditing.current) setXml(toXml(nodes, edges, dagId)); }, [nodes, edges, dagId]);
  useEffect(() => { graphRef.current = { dagId, name: dagName, nodes, edges }; }, [dagId, dagName, nodes, edges]);
  useEffect(() => { registryRef.current = registry; }, [registry]);
  const connect = useCallback(params => { if (!runningRef.current) setEdges(es => addEdge({ ...defaultEdge, ...params, id: uid(), label: '', data: { text: '' } }, es)); }, [setEdges]);
  const addNode = type => {
    const data = type === 'transform' ? { label: 'Transformation', endpoint: registry[0]?.endpoint || '', inputs: (registry[0]?.inputs || []).map(name => ({ id: uid(), name })), outputs: (registry[0]?.outputs || []).map(name => ({ id: uid(), name })) } : type === 'dag' ? { label: 'Nested DAG', dagId: '', inputs: [], outputs: [] } : type === 'input' ? { label: 'Input', interface: 'input', field: 'value', value: '', persist: false } : { label: 'Output', interface: 'output', value: '' };
    setNodes(ns => [...ns, { id: uid(), type, position: { x: 100 + ns.length * 35, y: 100 + ns.length * 35 }, data: { ...data, update, selectEndpoint, resolveDag, openDag } }]);
  };
  const save = async () => { try { setStatus('Saving…'); const result = await api('/api/graph', { method: 'PUT', body: JSON.stringify({ dagId, name: dagName.trim() || 'Untitled DAG', nodes: nodes.map(({ measured, selected, dragging, ...n }) => n), edges }) }); setDagId(result.dagId); setStatus(`Saved · DAG ID ${result.dagId}`); } catch (e) { setStatus(e.message); } };
  const run = async () => {
    if (runningRef.current) return;
    runningRef.current = true;
    setRunState('running'); setElapsed(0); setRunMessage('Starting graph…'); setRunLog([`[${new Date().toLocaleTimeString()}] Starting ${dagName}`]);
    setNodeStates(Object.fromEntries(nodes.map(n => [n.id, 'queued'])));
    setEdges(es => es.map(e => ({ ...e, data: { ...e.data, runText: null, transferred: null } })));
    let activeNode;
    const snapshot = { nodes: JSON.parse(JSON.stringify(nodes)), edges: JSON.parse(JSON.stringify(edges)), startedAt: new Date().toISOString(), states: {}, edgeValues: {}, updates: {}, status: 'failed' };
    try {
      const response = await fetch('/api/run/stream', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ dagId, nodes, edges }) });
      if (!response.ok) throw new Error(`Run failed (${response.status})`);
      const reader = response.body.getReader(), decoder = new TextDecoder();
      let buffer = '', resultReceived = false;
      const handle = event => {
        if (event.type === 'node-start') {
          snapshot.states[event.nodeId] = 'running';
          activeNode = event.nodeId;
          setNodeStates(states => ({ ...states, [event.nodeId]: 'running' }));
          setRunMessage(`Running ${nodes.find(n => n.id === event.nodeId)?.data.label || event.nodeId}…`);
          setRunLog(items => [...items, `▶ ${nodes.find(n => n.id === event.nodeId)?.data.label || event.nodeId}`]);
        } else if (event.type === 'node-complete') {
          snapshot.states[event.nodeId] = 'complete';
          snapshot.updates[event.nodeId] = event.update || {};
          activeNode = null; setNodeStates(states => ({ ...states, [event.nodeId]: 'complete' }));
          setRunLog(items => [...items, `✓ ${nodes.find(n => n.id === event.nodeId)?.data.label || event.nodeId}`]);
        } else if (event.type === 'node-skipped') {
          snapshot.states[event.nodeId] = 'skipped';
          snapshot.updates[event.nodeId] = event.update || { skipped: true };
          activeNode = null; setNodeStates(states => ({ ...states, [event.nodeId]: 'skipped' }));
          setRunLog(items => [...items, `⊘ ${nodes.find(n => n.id === event.nodeId)?.data.label || event.nodeId} skipped`]);
        } else if (event.type === 'edge') {
          if (event.transferred !== false) snapshot.edgeValues[event.edgeId] = event.text;
          setEdges(es => es.map(e => e.id === event.edgeId ? { ...e, data: { ...e.data, runText: event.transferred === false ? null : event.text, transferred: event.transferred !== false } } : e));
        } else if (event.type === 'result') {
          resultReceived = true;
          snapshot.dagDefinitions = event.dagDefinitions || {}; snapshot.dagInvocations = event.dagInvocations || [];
          if (event.error) { activeNode = event.nodeId || activeNode; throw new Error(event.error); }
          snapshot.status = 'complete'; snapshot.updates = event.updates;
          if (event.nodeStates) {
            snapshot.states = { ...event.nodeStates };
            setNodeStates({ ...event.nodeStates });
          }
          setNodes(ns => ns.map(n => ({ ...n, data: { ...n.data, ...(event.updates[n.id] || {}) } })));
          setRunState('complete'); setRunMessage(`Completed ${event.order.length} nodes`); setStatus('Run complete');
          setRunLog(items => [...items, `Completed ${event.order.length} nodes.`]);
        }
      };
      try {
        while (true) {
          const { value, done } = await reader.read();
          buffer += decoder.decode(value, { stream: !done });
          const lines = buffer.split('\n'); buffer = lines.pop();
          lines.filter(Boolean).forEach(line => handle(JSON.parse(line)));
          if (done) { if (buffer.trim()) handle(JSON.parse(buffer)); break; }
        }
        if (!resultReceived) throw new Error('Connection ended before the run completed.');
      } finally { reader.releaseLock(); }
      try { const freshRegistry = await api('/api/registry'); registryRef.current = freshRegistry; setRegistry(freshRegistry); } catch { /* Preserve successful execution if registry refresh fails. */ }
    } catch (e) {
      snapshot.error = e.message;
      if (activeNode) snapshot.states[activeNode] = 'failed';
      setRunState('failed'); setRunMessage(e.message); setStatus('Run failed');
      setRunLog(items => [...items, `ERROR: ${e.message}`]);
      setNodeStates(states => Object.fromEntries(Object.entries(states).map(([id, state]) => [id, id === activeNode ? 'failed' : state === 'queued' ? 'skipped' : state])));
    } finally { snapshot.finishedAt = new Date().toISOString(); setLastRun(snapshot); runningRef.current = false; }
  };
  const exportLastRun = () => {
    if (!lastRun) return;
    const runNodes = lastRun.nodes.map(n => ({ ...n, data: { ...n.data, ...(lastRun.updates[n.id] || {}) } }));
    const runEdges = lastRun.edges.map(e => ({ ...e, label: '', data: { text: lastRun.edgeValues[e.id] ?? '' } }));
    const doc = new DOMParser().parseFromString(toXml(runNodes, runEdges, dagId), 'application/xml');
    const root = doc.documentElement;
    root.setAttribute('status', lastRun.status);
    root.setAttribute('startedAt', lastRun.startedAt);
    root.setAttribute('finishedAt', lastRun.finishedAt);
    if (lastRun.error) root.setAttribute('error', lastRun.error);
    [...doc.querySelectorAll('nodes > node')].forEach((el, i) => {
      const node = runNodes[i];
      el.setAttribute('status', lastRun.states[node.id] || 'skipped');
      // Preserve original inputs even when a successful run clears them.
      if (node.type === 'input') el.setAttribute('submittedValue', lastRun.nodes[i].data.value || '');
      const values = doc.createElement('lastOutputs');
      Object.entries(lastRun.updates[node.id]?.lastOutputs || {}).forEach(([name, text]) => {
        const field = doc.createElement('field'); field.setAttribute('name', name); field.textContent = text; values.appendChild(field);
      });
      el.appendChild(values);
    });
    [...doc.querySelectorAll('edges > edge')].forEach((el, i) => {
      const edge = lastRun.edges[i];
      el.setAttribute('transferred', String(Object.hasOwn(lastRun.edgeValues, edge.id)));
      el.setAttribute('configuredText', edge.data?.text || '');
    });
    const definitions = doc.createElement('dagDefinitions');
    Object.entries(lastRun.dagDefinitions || {}).forEach(([id, graph]) => {
      const definition = doc.createElement('dagDefinition'); definition.setAttribute('dagId', id);
      const nested = new DOMParser().parseFromString(toXml(graph.nodes || [], graph.edges || [], id), 'application/xml').documentElement;
      definition.appendChild(doc.importNode(nested, true)); definitions.appendChild(definition);
    });
    root.appendChild(definitions);
    const invocations = doc.createElement('dagInvocations');
    (lastRun.dagInvocations || []).forEach(run => {
      const invocation = doc.createElement('invocation');
      ['id', 'dagId', 'parentInvocationId', 'status'].forEach(key => { if (run[key] != null) invocation.setAttribute(key, run[key]); });
      for (const section of ['inputs', 'outputs', 'values', 'edgeValues']) { const element = doc.createElement(section); Object.entries(run[section] || {}).forEach(([name, text]) => { const field = doc.createElement('field'); field.setAttribute('name', name); field.textContent = typeof text === 'object' ? JSON.stringify(text) : text; element.appendChild(field); }); invocation.appendChild(element); }
      invocations.appendChild(invocation);
    });
    root.appendChild(invocations);
    const blob = new Blob(['<?xml version="1.0" encoding="UTF-8"?>\n', new XMLSerializer().serializeToString(doc)], { type: 'application/xml;charset=utf-8' });
    const url = URL.createObjectURL(blob), link = document.createElement('a');
    link.href = url; link.download = `flowtext-run-${lastRun.startedAt.replaceAll(':', '-')}.xml`;
    document.body.appendChild(link); link.click(); link.remove(); setTimeout(() => URL.revokeObjectURL(url), 1000);
  };
  const applyXml = text => { setXml(text); xmlEditing.current = true; try { const parsed = fromXml(text); setDagId(parsed.dagId); setNodes(hydrate(parsed.nodes)); setEdges(parsed.edges); setNodeStates({}); setRunState('idle'); setXmlError(''); } catch (e) { setXmlError(e.message); } finally { setTimeout(() => { xmlEditing.current = false; }, 0); } };
  const applyDsl = (text, graph) => {
    setXml(text);
    setDagId(graph.dagId || '');
    setDagName(graph.name || 'Untitled DAG');
    setNodes(hydrate(graph.nodes));
    setEdges(graph.edges.map(e => ({ ...defaultEdge, ...e })));
    setNodeStates({});
    setRunState('idle');
    setXmlError('');
    setBreadcrumbs([]);
    setLastRun(null);
    setStatus(`DSL compiled · ${graph.nodes.length} nodes, ${graph.edges.length} edges`);
    setXmlOpen(true);
  };
  const openCompiledGraph = result => { applyDsl(result.xml, result.graph); setViewMode('editor'); };
  if (registryOpen) return <Registry items={registry} setItems={setRegistry} close={() => setRegistryOpen(false)} />;
  if (dagLibraryOpen) return <DagLibrary currentDagId={dagId} openDag={openFromLibrary} onDeleted={deletedId => { if (deletedId === dagId) { setDagId(''); setStatus('DAG deleted; the open canvas is now unsaved'); } }} close={() => setDagLibraryOpen(false)} />;
  if (viewMode === 'workspace') return <><WorkspacePage close={() => setViewMode('runner')} openDags={() => setDagLibraryOpen(true)} applyGraph={openCompiledGraph} openPatch={() => setWorkspacePatchOpen(true)}/>{workspacePatchOpen && <WorkspacePatchModal close={() => setWorkspacePatchOpen(false)}/>}</>;
  if (viewMode === 'runner') return <><RunnerView dagId={dagId} dagName={dagName} nodes={nodes} edges={edges} displayNodes={displayNodes} displayEdges={displayEdges} nodeTypes={nodeTypes} nodeStates={nodeStates} runState={runState} runMessage={runMessage} elapsed={elapsed} completed={completed} runLog={runLog} xml={xml} isRunning={isRunning} canExport={!!lastRun} onExport={exportLastRun} onRun={run} onEdit={() => setViewMode('editor')} onDags={() => setDagLibraryOpen(true)} onWorkspace={() => setViewMode('workspace')} onDsl={() => setDslOpen(true)} onWorkspacePatch={() => setWorkspacePatchOpen(true)} onInput={update} onEdge={setSelectedEdgeId}/>{selectedEdge && <EdgeModal edge={selectedEdge} nodes={nodes} close={() => setSelectedEdgeId(null)}/>} {dslOpen && <DslModal close={() => setDslOpen(false)} apply={applyDsl}/>} {workspacePatchOpen && <WorkspacePatchModal close={() => setWorkspacePatchOpen(false)}/>}</>;
  return <div className="app-shell">
    <header className="topbar"><div className="brand"><div className="brand-mark"><Braces size={20}/></div><div><input className="dag-name" aria-label="DAG name" value={dagName} disabled={isRunning} onChange={e => setDagName(e.target.value)}/><span>{dagId ? `DAG ${dagId}` : 'UNSAVED DAG'}</span></div></div><div className="actions"><button className="secondary" disabled={isRunning} onClick={() => setViewMode('runner')}><Play size={16}/> Runner</button><span className="status" role="status" aria-live="polite" title={status}>{status}</span><button className="secondary" disabled={isRunning} onClick={() => setWorkspacePatchOpen(true)}><FilePenLine size={16}/> Workspace patch</button><button className="secondary" disabled={isRunning} onClick={() => setDslOpen(true)}><Code2 size={16}/> Add DSL</button><button className="secondary" disabled={isRunning} onClick={() => setDagLibraryOpen(true)}><Network size={16}/> DAGs</button><button className="secondary" disabled={isRunning} onClick={() => setRegistryOpen(true)}><Database size={16}/> Transforms</button><button className="secondary" disabled={isRunning} onClick={save}><Save size={16}/> Save</button><button className="primary" disabled={isRunning || !nodes.length} onClick={run}>{isRunning ? <LoaderCircle className="spin" size={16}/> : <Play size={16} fill="currentColor"/>}{isRunning ? 'Running…' : 'Run graph'}</button></div></header>
    <div className="toolbar"><div className="breadcrumbs">{breadcrumbs.map((item, i) => <React.Fragment key={`${item.dagId}-${i}`}><button onClick={() => returnTo(i)}>{item.label}</button><span>›</span></React.Fragment>)}<strong>{breadcrumbs.length ? breadcrumbs.at(-1).childLabel : (dagId ? `DAG ${dagId.slice(0, 8)}` : 'UNSAVED DAG')}</strong></div><span>Add node</span><button disabled={isRunning} onClick={() => addNode('input')}><Plus size={15}/> Input</button><button disabled={isRunning} onClick={() => addNode('transform')}><Plus size={15}/> Transformation</button><button disabled={isRunning} onClick={() => addNode('dag')}><Network size={15}/> DAG</button><button disabled={isRunning} onClick={() => addNode('output')}><Plus size={15}/> Output</button></div>
    <main className={`workspace ${xmlOpen ? '' : 'xml-closed'}`}>
      <div className="canvas">
        {runState !== 'idle' && <div className={`run-status ${runState}`} role="status" aria-live="polite">
          {isRunning ? <LoaderCircle className="spin" size={18}/> : runState === 'failed' ? <AlertCircle size={18}/> : <CheckCircle2 size={18}/>}
          <div><strong>{runMessage}</strong><span>{completed} / {Object.keys(nodeStates).length} nodes completed · {elapsed}s{runState === 'failed' ? ' · Run stopped' : ''}</span><progress aria-label="Graph progress" value={completed} max={Object.keys(nodeStates).length || 1}/></div>
        </div>}
        <RunningContext.Provider value={isRunning}><RegistryContext.Provider value={registry}><ReactFlow nodes={displayNodes} edges={displayEdges} nodeTypes={nodeTypes} onNodesChange={onNodesChange} onEdgesChange={isRunning ? undefined : onEdgesChange} onConnect={connect} nodesConnectable={!isRunning} onEdgeClick={(_, edge) => setSelectedEdgeId(edge.id)} fitView minZoom={0.0001} deleteKeyCode={isRunning || selectedEdge ? null : ['Backspace', 'Delete']}><Background color="#29334a" gap={24} size={1}/><Controls/><MiniMap nodeColor={n => n.type === 'dag' ? '#39a9c9' : n.type === 'transform' ? '#7765e3' : n.type === 'input' ? '#3fb58f' : '#e9904b'} maskColor="rgba(8,12,22,.72)"/></ReactFlow></RegistryContext.Provider></RunningContext.Provider>
      </div>
      <section className="xml-panel"><button className="xml-heading" onClick={() => setXmlOpen(!xmlOpen)}><span><Braces size={17}/> Graph XML</span><span>{xmlOpen ? 'Hide' : 'Show'}</span></button>{xmlOpen && <><textarea disabled={isRunning} spellCheck="false" value={xml} onChange={e => applyXml(e.target.value)} /><div className={xmlError ? 'xml-error' : 'xml-ok'}>{xmlError || 'XML and canvas are in sync'}</div></>}</section>
    </main>
    {selectedEdge && <EdgeModal edge={selectedEdge} nodes={nodes} close={() => setSelectedEdgeId(null)}/>}
    {dslOpen && <DslModal close={() => setDslOpen(false)} apply={applyDsl}/>}
    {workspacePatchOpen && <WorkspacePatchModal close={() => setWorkspacePatchOpen(false)}/>}
  </div>;
}
createRoot(document.getElementById('root')).render(<App />);

