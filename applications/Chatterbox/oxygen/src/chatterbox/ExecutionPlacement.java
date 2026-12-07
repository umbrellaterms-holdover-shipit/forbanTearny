package chatterbox;

import java.util.*;
import java.io.IOException;
import java.nio.file.*;
import static chatterbox.Json.*;

/** Portable policy: decide using already-known capabilities and connectivity, not network probes.
 * Locality describes where execution happens, not whether an implementation uses the network.
 * Selection is performed once before dispatch. A failed operation is never implicitly repeated.
 */
final class ExecutionPlacement {
    enum Capability { KNOWLEDGE, SEARCH, GRAPH, CATALOG, EVIDENCE, FIELD, MIX, SYNTHESIS, AUDIO_ARTIFACT, DETERMINISTIC_AGENT, DELIBERATION, INFERENCE, UNATTENDED, SYNC }
    enum Mode { LOCAL_ONLY, PREFER_LOCAL, PREFER_SERVER, SERVER_ONLY }
    enum Network { OFFLINE, UNMETERED_ONLY, ANY }
    enum Link { DISCONNECTED, METERED, UNMETERED }
    enum Site { LOCAL, SERVER }
    enum Preset { INDEPENDENT, HYBRID, SERVER_HEAVY }
    enum Platform { DESKTOP, ANDROID, BROWSER }
    enum ProfilePreset { INDEPENDENT, HYBRID, SERVER_HEAVY, CUSTOM }
    record Policy(Mode mode,boolean fallback,Network network,boolean allowPaid){
        Policy{Objects.requireNonNull(mode);Objects.requireNonNull(network);}
    }
    record Candidate(boolean available,boolean usesNetwork,boolean paid,String reason){
        Candidate{reason=Objects.requireNonNullElse(reason,"");}
        static Candidate unavailable(String reason){return new Candidate(false,false,false,reason);}
    }
    record Decision(Site site,String reason){boolean available(){return site!=null;}}
    static Map<Capability,Policy> defaults(Preset preset){
        var policies=new EnumMap<Capability,Policy>(Capability.class);
        for(Capability c:Capability.values()){
            boolean heavy=Set.of(Capability.INFERENCE,Capability.DELIBERATION,Capability.UNATTENDED,Capability.SYNC).contains(c);
            Mode mode=switch(preset){
                case INDEPENDENT->Mode.LOCAL_ONLY;
                case HYBRID->heavy?Mode.PREFER_SERVER:Mode.PREFER_LOCAL;
                case SERVER_HEAVY->Mode.PREFER_SERVER;
            };
            // Presets never authorize spend, metered transfer, or implicit fallback.
            policies.put(c,new Policy(mode,false,mode==Mode.LOCAL_ONLY?Network.OFFLINE:Network.UNMETERED_ONLY,false));
        }
        return Collections.unmodifiableMap(policies);
    }
    private static String rejection(Policy p,Link link,Site site,Candidate c){
        if(!c.available())return c.reason().isBlank()?"capability unavailable":c.reason();
        if(c.paid()&&!p.allowPaid())return "paid execution not authorized";
        boolean network=site==Site.SERVER||c.usesNetwork();
        if(network&&(p.mode()==Mode.LOCAL_ONLY||p.network()==Network.OFFLINE))return "network forbidden";
        if(network&&link==Link.DISCONNECTED)return "offline";
        if(network&&p.network()==Network.UNMETERED_ONLY&&link!=Link.UNMETERED)return "metered transfer not authorized";
        return "";
    }
    static Decision choose(Policy p,Link link,Candidate local,Candidate server){
        Objects.requireNonNull(p);Objects.requireNonNull(link);Objects.requireNonNull(local);Objects.requireNonNull(server);
        Site first=(p.mode()==Mode.LOCAL_ONLY||p.mode()==Mode.PREFER_LOCAL)?Site.LOCAL:Site.SERVER;
        Site second=first==Site.LOCAL?Site.SERVER:Site.LOCAL;
        String why=rejection(p,link,first,first==Site.LOCAL?local:server);
        if(why.isEmpty())return new Decision(first,"selected "+first.name().toLowerCase(Locale.ROOT));
        if(!p.fallback()||p.mode()==Mode.LOCAL_ONLY||p.mode()==Mode.SERVER_ONLY)return new Decision(null,why);
        String alternative=rejection(p,link,second,second==Site.LOCAL?local:server);
        if(alternative.isEmpty())return new Decision(second,"preferred site unavailable: "+why);
        return new Decision(null,why+"; alternative: "+alternative);
    }
    /** Explicit per-capability resource ceiling. Unknown estimates never authorize work. */
    record Limits(long maxTransferBytes,long maxLocalMemoryBytes,boolean allowBackground,boolean allowWake){
        Limits{
            if(maxTransferBytes<0||maxLocalMemoryBytes<0)throw new IllegalArgumentException("Negative placement allowance");
        }
    }
    record Rule(Policy policy,Limits limits){
        Rule{Objects.requireNonNull(policy);Objects.requireNonNull(limits);}
    }
    /** Estimates supplied by an already-known adapter, not by a probe or model request.
     * -1 indicates unknown; 0 indicates no transfer/memory reservation required.
     */
    record Estimate(Candidate candidate,long transferBytes,long memoryBytes,boolean wakeRequired){
        Estimate{
            Objects.requireNonNull(candidate);
            if(transferBytes< -1||memoryBytes< -1)throw new IllegalArgumentException("Invalid estimate");
        }
    }
    record Conditions(Link link,boolean foreground,boolean explicitlyAuthorizeWake,boolean explicitlyAuthorizePaid,long availableLocalMemory){
        Conditions{
            Objects.requireNonNull(link);
            if(availableLocalMemory<0)throw new IllegalArgumentException("Invalid available memory");
        }
    }
    static Rule safeRule(Policy p){
        return new Rule(p,new Limits(p.mode()==Mode.LOCAL_ONLY?0:1024*1024,128L*1024*1024,false,false));
    }
    /** Native clients stay local by default; browser is server-heavy with explicit opt-in fallback. */
    static Profile platformDefaults(Platform platform){
        var result=new EnumMap<Capability,Rule>(Capability.class);
        for(Capability c:Capability.values()){
            Mode mode=platform==Platform.BROWSER?Mode.PREFER_SERVER:Mode.PREFER_LOCAL;
            if(platform==Platform.ANDROID&&c==Capability.UNATTENDED)mode=Mode.PREFER_SERVER;
            // Synchronization is never an automatic consequence of choosing a capability.
            if(c==Capability.SYNC)mode=Mode.LOCAL_ONLY;
            result.put(c,safeRule(new Policy(mode,platform!=Platform.BROWSER&&c!=Capability.UNATTENDED&&c!=Capability.SYNC,
                mode==Mode.LOCAL_ONLY?Network.OFFLINE:Network.UNMETERED_ONLY,false)));
        }
        return new Profile(ProfilePreset.CUSTOM,result);
    }
    static Profile profile(Preset preset){
        var result=new EnumMap<Capability,Rule>(Capability.class);
        defaults(preset).forEach((c,p)->result.put(c,safeRule(p)));
        return new Profile(ProfilePreset.valueOf(preset.name()),result);
    }
    record Profile(ProfilePreset preset,Map<Capability,Rule> rules){
        Profile{
            Objects.requireNonNull(preset);
            var copy=new EnumMap<Capability,Rule>(Capability.class);copy.putAll(rules);
            if(!copy.keySet().equals(EnumSet.allOf(Capability.class))||copy.containsValue(null))
                throw new IllegalArgumentException("Complete capability policies required");
            rules=Collections.unmodifiableMap(copy);
        }
        Profile with(Capability c,Rule rule){
            var next=new EnumMap<Capability,Rule>(Capability.class);next.putAll(rules);next.put(c,rule);
            return new Profile(ProfilePreset.CUSTOM,next);
        }
        Map<String,Object> json(){
            var rows=new TreeMap<String,Object>();
            rules.forEach((c,r)->rows.put(c.name(),obj("mode",r.policy().mode().name(),"fallback",r.policy().fallback(),
                "network",r.policy().network().name(),"allow_paid",r.policy().allowPaid(),
                "max_transfer_bytes",r.limits().maxTransferBytes(),"max_local_memory_bytes",r.limits().maxLocalMemoryBytes(),
                "allow_background",r.limits().allowBackground(),"allow_wake",r.limits().allowWake())));
            return obj("version",1,"preset",preset.name(),"rules",rows);
        }
        static Profile parse(Object raw)throws IOException{
            try{
                var body=map(raw);
                if(!body.keySet().equals(Set.of("version","preset","rules"))||!(body.get("version") instanceof Number n)||n.doubleValue()!=1)
                    throw new IOException("Unsupported placement profile");
                var rules=new EnumMap<Capability,Rule>(Capability.class);
                for(var e:map(body.get("rules")).entrySet()){
                    var row=map(e.getValue());
                    if(!row.keySet().equals(Set.of("mode","fallback","network","allow_paid","max_transfer_bytes","max_local_memory_bytes","allow_background","allow_wake")))
                        throw new IOException("Unexpected placement rule fields");
                    for(String key:List.of("fallback","allow_paid","allow_background","allow_wake"))
                        if(!(row.get(key) instanceof Boolean))throw new IOException("Expected boolean placement setting");
                    for(String key:List.of("max_transfer_bytes","max_local_memory_bytes"))
                        if(!(row.get(key) instanceof Long||row.get(key) instanceof Integer))throw new IOException("Expected integer allowance");
                    var p=new Policy(Mode.valueOf(s(row,"mode")),b(row,"fallback"),Network.valueOf(s(row,"network")),b(row,"allow_paid"));
                    var l=new Limits(((Number)row.get("max_transfer_bytes")).longValue(),((Number)row.get("max_local_memory_bytes")).longValue(),b(row,"allow_background"),b(row,"allow_wake"));
                    rules.put(Capability.valueOf(e.getKey()),new Rule(p,l));
                }
                // Version-1 files predating audio transfer separation have exactly one missing rule.
                // Preserve the user's previous MIX transfer restrictions, never broaden them.
                var legacy=EnumSet.allOf(Capability.class);legacy.remove(Capability.AUDIO_ARTIFACT);
                if(rules.keySet().equals(legacy))rules.put(Capability.AUDIO_ARTIFACT,rules.get(Capability.MIX));
                return new Profile(ProfilePreset.valueOf(s(body,"preset")),rules);
            }catch(RuntimeException e){throw new IOException("Invalid placement profile",e);}
        }
    }
    /** Machine-local settings, never replicated with vault contents. */
    static Profile load(Path machineProfile,Platform platform)throws IOException{
        Path file=profileFile(machineProfile);
        if(!Files.exists(file,LinkOption.NOFOLLOW_LINKS))return platformDefaults(platform);
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>64*1024)throw new IOException("Invalid placement profile file");
        try{return Profile.parse(read(file));}catch(RuntimeException e){throw new IOException("Malformed placement profile",e);}
    }
    static void save(Path machineProfile,Profile profile)throws IOException{
        write(profileFile(machineProfile),profile.json());
    }
    private static Path profileFile(Path machineProfile)throws IOException{
        Path dir=machineProfile.toAbsolutePath().normalize();
        for(Path p=dir;p!=null;p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked placement profile");
        Path file=dir.resolve("placement.json");
        if(Files.isSymbolicLink(file))throw new IOException("Linked placement settings");
        return file;
    }
    private static String reject(Rule rule,Conditions env,Site site,Estimate estimate){
        var p=rule.policy();var l=rule.limits();var candidate=estimate.candidate();
        String basic=rejection(p,env.link(),site,candidate);if(!basic.isEmpty())return basic;
        if(!env.foreground()&&!l.allowBackground())return "background execution not authorized";
        if(candidate.paid()&&!env.explicitlyAuthorizePaid())return "paid dispatch requires explicit authorization";
        if(estimate.wakeRequired()&&(!l.allowWake()||!env.explicitlyAuthorizeWake()||site!=Site.SERVER))
            return "server wake not authorized";
        boolean online=site==Site.SERVER||candidate.usesNetwork();
        if(online&&(estimate.transferBytes()<0||estimate.transferBytes()>l.maxTransferBytes()))return "transfer estimate unknown or exceeds allowance";
        if(site==Site.LOCAL&&(estimate.memoryBytes()<0||estimate.memoryBytes()>Math.min(l.maxLocalMemoryBytes(),env.availableLocalMemory())))
            return "local resource estimate unknown or exceeds allowance";
        return "";
    }
    static Decision choose(Rule rule,Conditions env,Estimate local,Estimate server){
        var p=rule.policy();
        Site first=(p.mode()==Mode.LOCAL_ONLY||p.mode()==Mode.PREFER_LOCAL)?Site.LOCAL:Site.SERVER;
        Site second=first==Site.LOCAL?Site.SERVER:Site.LOCAL;
        String why=reject(rule,env,first,first==Site.LOCAL?local:server);
        if(why.isEmpty())return new Decision(first,"selected "+first.name().toLowerCase(Locale.ROOT));
        if(!p.fallback()||p.mode()==Mode.LOCAL_ONLY||p.mode()==Mode.SERVER_ONLY)return new Decision(null,why);
        String other=reject(rule,env,second,second==Site.LOCAL?local:server);
        return other.isEmpty()?new Decision(second,"preferred site unavailable: "+why):new Decision(null,why+"; alternative: "+other);
    }
    static Map<String,Object> effective(Profile profile,Capability capability,Conditions env,Estimate local,Estimate server){
        var rule=profile.rules().get(capability);var decision=choose(rule,env,local,server);
        return obj("capability",capability.name(),"mode",rule.policy().mode().name(),"fallback",rule.policy().fallback(),
            "local_supported",local.candidate().available(),"server_supported",server.candidate().available(),
            "site",decision.site()==null?null:decision.site().name(),"available",decision.available(),"reason",decision.reason());
    }
    @FunctionalInterface interface Operation<T>{T run()throws Exception;}
    static <T> T execute(Decision choice,Operation<T> local,Operation<T> server)throws Exception{
        if(!choice.available())throw new IllegalStateException(choice.reason());
        // Never fall back after dispatch: an interrupted mutation may already have committed.
        return (choice.site()==Site.LOCAL?local:server).run();
    }
}
