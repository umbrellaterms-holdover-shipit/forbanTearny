// Browser audio feature admission, independent of the application shell.
// Uses the common v1 placement rule fields. No probes, wake, synthesis or network here.
export function authorizeBrowserAudio(profile, capability, site, facts) {
  const {connected=false, metered=true, foreground=false, remoteConsent=false,
    verified=false, usesNetwork=false, paid=false, wake=false, bytes=0, memory=0, availableMemory=0} = facts;
  if (!['FIELD','MIX','SYNTHESIS','AUDIO_ARTIFACT'].includes(capability) || !['LOCAL','SERVER'].includes(site)) throw Error('Invalid audio capability or site');
  const rules=profile?.rules, rule=rules?.[capability] ?? (capability==='AUDIO_ARTIFACT'?rules?.MIX:null);
  if (profile?.version!==1 || !rule || !['LOCAL_ONLY','PREFER_LOCAL','PREFER_SERVER','SERVER_ONLY'].includes(rule.mode) ||
      !['OFFLINE','UNMETERED_ONLY','ANY'].includes(rule.network)) throw Error('Invalid audio placement rule');
  if (!verified || paid || wake) throw Error('Audio adapter unavailable or requires unsupported paid/wake admission');
  const preferred=rule.mode==='LOCAL_ONLY'||rule.mode==='PREFER_LOCAL'?'LOCAL':'SERVER';
  if (site!==preferred && (!rule.fallback || rule.mode.endsWith('_ONLY'))) throw Error('Audio site not permitted');
  if (!foreground && rule.allow_background!==true) throw Error('Background audio not authorized');
  const network=site==='SERVER'||usesNetwork;
  if (network && (!remoteConsent || !connected || rule.mode==='LOCAL_ONLY' || rule.network==='OFFLINE' || (metered && rule.network==='UNMETERED_ONLY'))) throw Error('Audio network transfer not authorized');
  const bounded=(n,max)=>Number.isSafeInteger(n)&&n>=0&&Number.isSafeInteger(max)&&max>=n;
  if (network && !bounded(bytes,rule.max_transfer_bytes)) throw Error('Audio transfer estimate exceeds allowance');
  if (site==='LOCAL' && (!bounded(memory,rule.max_local_memory_bytes)||!bounded(memory,availableMemory))) throw Error('Local audio memory estimate exceeds allowance');
  return Object.freeze({capability,site,bytes:network?bytes:0,memory:site==='LOCAL'?memory:0});
}

// Explicit operation on a previously verified adapter; no alternate dispatch on failure.
export async function runBrowserAudio(profile, capability, site, facts, operation) {
  const admission=authorizeBrowserAudio(profile,capability,site,facts);
  return operation(admission);
}
