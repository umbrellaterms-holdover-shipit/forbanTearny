package capabilities;

import shared.Json;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.security.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static java.nio.file.StandardOpenOption.*;

/** A bounded, immutable Git-source workspace. No generated code execution. */
public final class AntWorkspace {
    static final int MAX_FILE=256_000, MAX_ACTIONS=64, MAX_STAGE=64*1024*1024;
    static final Set<String> SUFFIX=Set.of(".py",".java",".md",".xml",".txt");
    static final List<String> PREFIX=List.of("src/","java/src/","java/tests/","tests/","docs/",".run/","scripts/","scratch/");
    static final Set<String> PROTECTED=Set.of("src/forbantearny/ant_tools.py","src/forbantearny/ant_colony.py",
        "src/forbantearny/worker_ants.py","src/forbantearny/playground/ant_adapter.py","java/src/toys/AntColonyPlayground.java",
        "java/src/shared/RepositoryRoot.java","java/src/shared/PlaygroundCredentials.java","java/src/shared/PlaygroundSettings.java");
    final Path root,folder;
    final String revision;
    final List<String> scope;
    private List<String> writeScope;
    private boolean dashboardShellAuthorized;
    final Map<String,String> files;
    boolean live;
    final Map<String,byte[]> originals=new HashMap<>(),changes=new LinkedHashMap<>();
    final Set<String> evidence=new TreeSet<>();
    private Set<String> javaContextInventory;

    public AntWorkspace(Path root,String revision,List<String> scope,Path folder)throws Exception{
        this(root,revision,scope,folder,inventory(root,revision));
    }
    AntWorkspace(Path root,String revision,List<String> scope,Path folder,Map<String,String> files)throws IOException{
        this.root=root.toRealPath();this.revision=revision;this.scope=List.copyOf(scope);this.writeScope=this.scope;this.folder=folder;this.files=Map.copyOf(files);
        Files.createDirectories(folder);
    }
    /** Capture the scoped evolving checkout, including newly delivered sources.
     * Only tracked or non-ignored source files, and exact explicitly scoped new files. */
    static AntWorkspace live(Path root,String revision,List<String> scope,Path folder)throws Exception{
        root=root.toRealPath();
        Map<String,String> inventory=new TreeMap<>();
        Map<String,byte[]> captured=new HashMap<>();
        long size=0;
        for(String name:utf8(git(root,"ls-files","-z","--cached","--others","--exclude-standard","--","java/src","java/tests","src","tests","docs",".run","scripts","scratch")).split("\\x00")){
            if(inventory.containsKey(name)||scope.stream().noneMatch(s->name.equals(s)||name.startsWith(s.endsWith("/")?s:s+"/")))continue;
            try{safe(name);}catch(IllegalArgumentException denied){continue;}
            byte[] data=working(path(root,name));if(data==null)continue;
            utf8(data);size+=data.length;if(size>MAX_STAGE)throw new IOException("Scoped workspace snapshot cap");
            inventory.put(name,sha(data));captured.put(name,data);
        }
        // Capture absent explicit targets as well, so a concurrent creation
        // is detected rather than read as our original during a later turn.
        for(String name:scope){
            try{safe(name);}catch(IllegalArgumentException denied){continue;}
            if(!captured.containsKey(name)){
                byte[] data=working(path(root,name));
                if(data!=null)throw new IOException("Explicit source is ignored or outside checkout inventory: "+name);
                captured.put(name,null);
            }
        }
        AntWorkspace ws=new AntWorkspace(root,revision,scope,folder,inventory);
        ws.live=true;ws.originals.putAll(captured);return ws;
    }
    static Map<?,?> map(Object o){if(o instanceof Map<?,?> m)return m;throw new IllegalArgumentException("Expected JSON object");}
    static List<?> list(Object o){if(o instanceof List<?> l)return l;throw new IllegalArgumentException("Expected JSON array");}
    static String text(Object o){if(o instanceof String s)return s;throw new IllegalArgumentException("Expected text");}
    static String text(Map<?,?> m,String k){return text(m.get(k));}
    static long num(Object o){return o instanceof Number n?n.longValue():0;}
    static String sha(byte[] b){
        if(b==null)return null;
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
        catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
    }
    static String digestText(String s){return sha(s.getBytes(StandardCharsets.UTF_8));}
    static String structuralName(String s){
        if(s==null||!s.matches("[A-Za-z0-9_. /-]{1,240}")||PREFIX.stream().noneMatch(s::startsWith)
            ||SUFFIX.stream().noneMatch(s.toLowerCase(Locale.ROOT)::endsWith))throw new IllegalArgumentException("Path outside source categories");
        for(String p:s.split("/",-1)){
            String lower=p.toLowerCase(Locale.ROOT),stem=p.split("\\.",-1)[0].toUpperCase(Locale.ROOT);
            if(p.isEmpty()||p.equals(".")||p.equals("..")||p.endsWith(".")||p.endsWith(" ")||
                stem.matches("CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]"))
                throw new IllegalArgumentException("Unsafe source path");
        }
        return s;
    }
    static String safe(String s){
        structuralName(s);
        for(String p:s.split("/"))if(p.toLowerCase(Locale.ROOT).matches(".*(secret|credential|api.?key|password|token.?file|private).*"))
            throw new IllegalArgumentException("Sensitive source path denied");
        return s;
    }
    static boolean javaSource(String p){return (p.startsWith("java/src/")||p.startsWith("java/tests/"))&&p.endsWith(".java");}
    static String compilerName(String p){
        structuralName(p);
        if(!javaSource(p))throw new IllegalArgumentException("Not a Java source path");
        return p;
    }
    static Path path(Path root,String name)throws IOException{return checkedPath(root,name,false);}
    private static Path checkedPath(Path root,String name,boolean compilerOnly)throws IOException{
        if(compilerOnly)compilerName(name);else safe(name);
        Path p=root;
        for(String part:name.split("/")){
            p=p.resolve(part);
            if(Files.exists(p,LinkOption.NOFOLLOW_LINKS)){
                var a=Files.readAttributes(p,java.nio.file.attribute.BasicFileAttributes.class,LinkOption.NOFOLLOW_LINKS);
                if(a.isSymbolicLink()||a.isOther()||!p.toRealPath().startsWith(root))throw new IOException("Link or reparse point denied");
                if(a.isRegularFile()&&Files.getFileStore(p).supportsFileAttributeView("unix")){
                    Object n=Files.getAttribute(p,"unix:nlink",LinkOption.NOFOLLOW_LINKS);
                    if(n instanceof Number count&&count.longValue()>1)throw new IOException("Hardlinked file denied");
                }
            }
        }
        if(!p.normalize().startsWith(root))throw new IOException("Path escapes root");
        return p;
    }
    void restrictWrites(List<String> scope){writeScope=List.copyOf(scope);}
    void authorizeDashboardShell(){dashboardShellAuthorized=true;}
    String check(String p,boolean write)throws IOException{
        safe(p);
        if(scope.stream().noneMatch(s->p.equals(s)||p.startsWith(s.endsWith("/")?s:s+"/")))throw new IllegalArgumentException("Outside job scope: "+p);
        if(write&&writeScope.stream().noneMatch(s->p.equals(s)||p.startsWith(s.endsWith("/")?s:s+"/")))throw new IllegalArgumentException("Write outside authorized deliverables: "+p);
        if(write&&(p.startsWith("java/tests/Supervisor")||p.startsWith("scratch/")||(PROTECTED.contains(p)&&!(dashboardShellAuthorized&&p.equals("java/src/toys/AntColonyPlayground.java")))||p.startsWith("java/src/capabilities/Ant")||p.equals("docs/PLAYGROUND-PLAN.md")||p.equals("docs/WORKER-ANTS.md")||p.startsWith("src/forbantearny/llm/")||
            p.startsWith("src/forbantearny/playground/error_details")||p.startsWith("java/src/shared/Json")))
            throw new IllegalArgumentException("Worker infrastructure protected");
        path(root,p);return p;
    }
    static byte[] bounded(Path p,int cap)throws IOException{
        if(!Files.isRegularFile(p,LinkOption.NOFOLLOW_LINKS)||Files.size(p)>cap)throw new IOException("Missing or oversized file");
        try(InputStream in=Files.newInputStream(p)){byte[] b=in.readNBytes(cap+1);if(b.length>cap)throw new IOException("File too large");return b;}
    }
    static byte[] working(Path p)throws IOException{return Files.exists(p,LinkOption.NOFOLLOW_LINKS)?bounded(p,MAX_FILE):null;}
    static String utf8(byte[] data)throws IOException{
        try{return StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString();}
        catch(java.nio.charset.CharacterCodingException e){throw new IOException("Not UTF-8 source",e);}
    }
    static void atomic(Path p,byte[] data)throws IOException{
        Files.createDirectories(p.getParent());Path t=Files.createTempFile(p.getParent(),".ant-",".tmp");
        try{
            try(FileChannel c=FileChannel.open(t,WRITE,TRUNCATE_EXISTING)){var b=java.nio.ByteBuffer.wrap(data);while(b.hasRemaining())c.write(b);c.force(true);}
            Files.move(t,p,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
        }finally{Files.deleteIfExists(t);}
    }
    static void json(Path p,Object data)throws IOException{atomic(p,(Json.write(data)+"\n").getBytes(StandardCharsets.UTF_8));}
    static Map<?,?> readJson(Path p)throws IOException{return map(Json.read(utf8(bounded(p,4*1024*1024))));}
    record Command(int code,byte[] output){}
    static Command command(Path root,List<String> argv,int seconds,int cap)throws Exception{
        // Redirect to a temporary file: no pipe deadlock or unbounded Java heap use.
        Path output=Files.createTempFile("ant-command-",".txt");
        Process proc=null;
        try{
            ProcessBuilder pb=new ProcessBuilder(argv).directory(root.toFile()).redirectErrorStream(true).redirectOutput(output.toFile());
            pb.environment().remove("OPENROUTER_API_KEY");pb.environment().remove("JAVA_TOOL_OPTIONS");
            pb.environment().remove("JDK_JAVA_OPTIONS");pb.environment().remove("JDK_JAVAC_OPTIONS");
            pb.environment().remove("_JAVA_OPTIONS");pb.environment().put("GIT_TERMINAL_PROMPT","0");
            proc=pb.start();
            proc.getOutputStream().close();
            if(!proc.waitFor(seconds,TimeUnit.SECONDS))throw new IOException("Tool timed out");
            return new Command(proc.exitValue(),bounded(output,cap));
        }finally{if(proc!=null&&proc.isAlive())proc.destroyForcibly();Files.deleteIfExists(output);}
    }
    static byte[] git(Path root,String... args)throws Exception{
        List<String> argv=new ArrayList<>(List.of("git","-c","core.quotepath=false"));argv.addAll(List.of(args));
        Command c=command(root,argv,30,8*1024*1024);
        if(c.code()!=0)throw new IOException("Git command failed");return c.output();
    }
    static String revision(Path root)throws Exception{
        String rev=utf8(git(root,"rev-parse","HEAD")).trim();
        if(!rev.matches("[0-9a-f]{40,64}"))throw new IOException("Local Git revision unavailable");return rev;
    }
    static Map<String,String> inventory(Path root,String rev)throws Exception{return inventory(root,rev,false);}
    // Compiler input is not a model tool. Enumerate all tracked Java source,
    // including protected credential-handling classes, without widening model
    // read/write scope or reading any key files.
    static Map<String,String> compilerInventory(Path root,String rev)throws Exception{return inventory(root,rev,true);}
    static Map<String,String> inventory(Path root,String rev,boolean compilerOnly)throws Exception{
        Map<String,String> out=new TreeMap<>();
        for(String row:utf8(git(root,"ls-tree","-rz",rev)).split("\\x00")){
            int tab=row.indexOf('\t');if(tab<0)continue;
            String[] meta=row.substring(0,tab).split(" ");String name=row.substring(tab+1);
            if(compilerOnly&&!javaSource(name))continue;
            if(meta.length!=3||!meta[1].equals("blob")||!Set.of("100644","100755").contains(meta[0])){
                if(compilerOnly)throw new IOException("Unsupported tracked Java source type");
                continue;
            }
            if(compilerOnly)out.put(compilerName(name),meta[2]);
            else try{out.put(safe(name),meta[2]);}catch(IllegalArgumentException ignored){}
        }
        return out;
    }
    static byte[] committedBytes(Path root,String hash)throws Exception{
        if(!hash.matches("[0-9a-f]{40,64}")||Long.parseLong(utf8(git(root,"cat-file","-s",hash)).trim())>MAX_FILE)
            throw new IOException("Source exceeds cap");
        byte[] data=git(root,"cat-file","blob",hash);
        if(data.length>MAX_FILE)throw new IOException("Source exceeds cap");
        utf8(data);return data;
    }
    byte[] original(String name)throws Exception{
        if(!originals.containsKey(name)){
            String hash=files.get(name);
            originals.put(name,live||hash==null?null:committedBytes(root,hash));
        }
        return originals.get(name);
    }
    byte[] current(String name)throws Exception{check(name,false);return changes.containsKey(name)?changes.get(name):original(name);}
    // This separate path is only used by host-selected read-only Java lookup.
    // It does not change the job scope, write scope, or model tool permissions.
    Set<String> javaContextNames()throws Exception{
        if(javaContextInventory==null){
            Set<String> names=new TreeSet<>();
            if(live){
                for(String name:utf8(git(root,"ls-files","-z","--cached","--others","--exclude-standard","--","java/src")).split("\\x00"))
                    if(AntJavaContext.allowed(name))names.add(name);
            }else for(String name:files.keySet())if(AntJavaContext.allowed(name))names.add(name);
            javaContextInventory=Set.copyOf(names);
        }
        Set<String> names=new TreeSet<>(javaContextInventory);
        for(String name:changes.keySet())if(AntJavaContext.allowed(name))names.add(name);
        return names;
    }
    byte[] javaContextBytes(String name)throws Exception{
        if(!AntJavaContext.allowed(name)||!javaContextNames().contains(name))throw new IllegalArgumentException("Not a permitted local Java definition");
        if(changes.containsKey(name))return changes.get(name);
        if(!originals.containsKey(name)&&live){
            byte[] data=working(path(root,name));if(data!=null)utf8(data);
            originals.put(name,data);
        }
        return original(name);
    }
    public List<String> names(String contains){
        if(contains.length()>100)throw new IllegalArgumentException("Filter too long");
        Set<String> names=new TreeSet<>(files.keySet());names.addAll(changes.keySet());
        return names.stream().filter(p->scope.stream().anyMatch(s->p.equals(s)||p.startsWith(s.endsWith("/")?s:s+"/")))
            .filter(p->p.toLowerCase(Locale.ROOT).contains(contains.toLowerCase(Locale.ROOT)))
            .filter(p->!changes.containsKey(p)||changes.get(p)!=null).limit(400).toList();
    }
    public Map<String,Object> read(String name,int start,int count)throws Exception{
        if(start<1||count<1)throw new IllegalArgumentException("Read requires start >= 1 and count >= 1");
        int requested=count;count=Math.min(count,240);
        byte[] raw=current(name);if(raw==null)throw new IOException("Source missing");
        evidence.add(name);String[] lines=utf8(raw).split("(?<=\\n)",-1);
        StringBuilder out=new StringBuilder();
        for(int i=start-1;i<lines.length&&i<(long)start-1+count&&out.length()<16000;i++)out.append(lines[i]);
        int end=Math.min(lines.length,(int)Math.min(Integer.MAX_VALUE,(long)start-1+count));
        String body=out.substring(0,Math.min(16000,out.length()));
        // If the text cap cuts the page, compute the next unread line from
        // the actual returned text, not the requested range.
        int complete=0;for(int i=0;i<body.length();i++)if(body.charAt(i)=='\n')complete++;
        int next=out.length()>16000?start+Math.max(1,complete):Math.max(start,end+1);
        return Map.of("path",name,"sha256",sha(raw),"start",start,"lines",lines.length,"text",body,
            "requested_count",requested,"next_start",next,"more",next<=lines.length);
    }
    // Literal search over the scoped snapshot. No regex from an untrusted model.
    // A continuation cursor is a path, so searches can cover large directories
    // without reading the entire repository into one inference context.
    public Map<String,Object> search(String query,String contains,String after,int maxFiles,int maxHits)throws Exception{
        if(query.isBlank()||query.length()>240||query.indexOf('\n')>=0||query.indexOf('\r')>=0||
            contains.length()>100||maxFiles<1||maxHits<1)
            throw new IllegalArgumentException("Invalid literal search limits");
        maxFiles=Math.min(80,maxFiles);maxHits=Math.min(80,maxHits);
        Set<String> all=new TreeSet<>(files.keySet());all.addAll(changes.keySet());
        List<String> eligible=all.stream().filter(p->p.compareTo(after)>0)
            .filter(p->scope.stream().anyMatch(s->p.equals(s)||p.startsWith(s.endsWith("/")?s:s+"/")))
            .filter(p->p.toLowerCase(Locale.ROOT).contains(contains.toLowerCase(Locale.ROOT)))
            .filter(p->!changes.containsKey(p)||changes.get(p)!=null).toList();
        List<Map<String,Object>> hits=new ArrayList<>();int scanned=0,skipped=0;
        String cursor=after;
        for(String name:eligible){
            if(scanned>=maxFiles||hits.size()>=maxHits)break;
            cursor=name;scanned++;
            byte[] raw;
            try{raw=current(name);}catch(IOException ex){skipped++;continue;}
            if(raw==null)continue;
            String[] lines=utf8(raw).split("\\R",-1);String hash=sha(raw);
            for(int i=0;i<lines.length&&hits.size()<maxHits;i++){
                int at=lines[i].indexOf(query);
                if(at<0)continue;
                evidence.add(name);
                int start=Math.max(0,at-80),end=Math.min(lines[i].length(),at+query.length()+120);
                hits.add(Map.of("path",name,"line",i+1,"sha256",hash,"text",lines[i].substring(start,end)));
            }
        }
        return Map.of("hits",hits,"scanned",scanned,"skipped",skipped,"next_after",cursor,
            "more",scanned<eligible.size(),"note","At most one hit per line; a hit cap can omit later matches in the last file. Read that file for full content.");
    }
    static int occurrences(String source,String target){
        if(target.isEmpty())throw new IllegalArgumentException("Empty replacement target");
        int count=0,at=0;
        while((at=source.indexOf(target,at))>=0){count++;at+=target.length();}
        return count;
    }
    public String changeFingerprint()throws Exception{return digestText(Json.write(manifest()));}
    // Destination is selected by the trusted host before inference; response is
    // source, never an instruction or a path. Preserve all existing write guards.
    boolean stageNativeSource(String name,String source,String expectedHash)throws Exception{
        check(name,true);
        byte[] before=current(name);
        if(!Objects.equals(sha(before),expectedHash))throw new IOException("Native source changed during inference");
        byte[] after=source.getBytes(StandardCharsets.UTF_8);
        if(after.length==0||after.length>MAX_FILE)throw new IllegalArgumentException("Native source size");
        if(!meaningfulChange(name,before,after))return false;
        Set<String> names=new HashSet<>(files.keySet());names.addAll(changes.keySet());
        for(String other:names)if(!other.equals(name)&&other.equalsIgnoreCase(name)&&current(other)!=null)
            throw new IllegalArgumentException("Case collision");
        if(!changes.containsKey(name)&&changes.size()>=MAX_ACTIONS)throw new IllegalArgumentException("Mutation cap");
        evidence.add(name);changes.put(name,after);save();return true;
    }

    public Map<String,Object> actions(List<?> actions,boolean trusted)throws Exception{
        if(actions.isEmpty()||actions.size()>MAX_ACTIONS)throw new IllegalArgumentException("Action batch limit");
        Map<String,byte[]> pending=new LinkedHashMap<>(changes);
        for(Object obj:actions){
            Map<?,?> a=map(obj);String op=text(a,"op"),name=check(text(a,"path"),true);
            byte[] before=pending.containsKey(name)?pending.get(name):original(name);
            if(Set.of("copy","move","replace","replace-all").contains(op)){
                if(before==null||!(trusted&&"auto".equals(a.get("sha256")))&&a.containsKey("sha256")&&!Objects.equals(sha(before),a.get("sha256")))
                    throw new IllegalArgumentException("Source hash mismatch for "+name+"; current SHA-256: "+sha(before));
                if(!trusted&&Set.of("copy","move").contains(op)&&!a.containsKey("sha256"))throw new IllegalArgumentException("Read source before moving or copying");
                evidence.add(name);
            }
            switch(op){
                case "copy","move"->{
                    String to=check(text(a,"to"),true);
                    if(name.equalsIgnoreCase(to)||(pending.containsKey(to)?pending.get(to):original(to))!=null)throw new IllegalArgumentException("Destination exists");
                    pending.put(to,before);if(op.equals("move"))pending.put(name,null);
                }
                case "replace"->{
                    String source=utf8(before),old=text(a,"old"),replacement=text(a,"new");int at=source.indexOf(old);
                    if(old.isEmpty()||at<0||source.indexOf(old,at+1)>=0)throw new IllegalArgumentException("Exact replacement must match once");
                    pending.put(name,(source.substring(0,at)+replacement+source.substring(at+old.length())).getBytes(StandardCharsets.UTF_8));
                }
                case "replace-all"->{
                    String source=utf8(before),old=text(a,"old"),replacement=text(a,"new");
                    long expected=num(a.get("expected"));
                    if(expected<1||expected>10000||occurrences(source,old)!=expected)
                        throw new IllegalArgumentException("Exact replacement count mismatch");
                    long length=(long)source.length()+expected*((long)replacement.length()-old.length());
                    if(length>MAX_FILE)throw new IllegalArgumentException("Replacement exceeds size cap");
                    pending.put(name,source.replace(old,replacement).getBytes(StandardCharsets.UTF_8));
                }
                case "create"->{if(before!=null)throw new IllegalArgumentException("Create target exists");pending.put(name,text(a,"text").getBytes(StandardCharsets.UTF_8));}
                default->throw new IllegalArgumentException("Unknown action");
            }
            if(pending.size()>MAX_ACTIONS||pending.values().stream().anyMatch(b->b!=null&&b.length>MAX_FILE))throw new IllegalArgumentException("Mutation cap");
        }
        Set<String> names=new HashSet<>(files.keySet());names.addAll(pending.keySet());
        names.removeIf(p->pending.containsKey(p)&&pending.get(p)==null);
        if(names.stream().map(p->p.toLowerCase(Locale.ROOT)).distinct().count()!=names.size())throw new IllegalArgumentException("Case collision");
        changes.clear();changes.putAll(pending);
        Map<String,Object> hashes=new TreeMap<>();changes.forEach((p,b)->hashes.put(p,sha(b)));
        return Map.of("changed",new ArrayList<>(changes.keySet()),"count",changes.size(),"hashes",hashes);
    }
    List<Map<String,Object>> manifest()throws Exception{
        List<Map<String,Object>> rows=new ArrayList<>();
        for(String p:new TreeSet<>(changes.keySet())){
            byte[] a=original(p),b=changes.get(p);if(Arrays.equals(a,b))continue;
            Map<String,Object> row=new LinkedHashMap<>();row.put("path",p);row.put("before",sha(a));row.put("after",sha(b));rows.add(row);
        }return rows;
    }
    public List<Map<String,Object>> save()throws Exception{
        var rows=manifest();
        for(var row:rows){
            String p=text(row,"path");byte[] a=original(p),b=changes.get(p);
            if(a!=null)atomic(folder.resolve("before").resolve(p),a);
            if(b!=null)atomic(folder.resolve("after").resolve(p),b);
        }
        json(folder.resolve("manifest.json"),Map.of("revision",revision,"files",rows));return rows;
    }
    static byte[] normalize(byte[] b)throws IOException{return b==null?null:utf8(b).replace("\r\n","\n").getBytes(StandardCharsets.UTF_8);}
    // A final newline is not an implementation. Keep conflict checks byte-
    // faithful; this comparison is only for deliverable acceptance.
    static boolean meaningfulChange(String name,byte[] before,byte[] after)throws IOException{
        if(before==null||after==null)return before!=after;
        String a=utf8(normalize(before)),b=utf8(normalize(after));
        if(name.endsWith(".java"))return !a.stripTrailing().equals(b.stripTrailing());
        return !a.equals(b);
    }
    public int apply()throws Exception{
        var rows=save();Set<String> checked=new HashSet<>(evidence);checked.addAll(changes.keySet());
        for(String p:checked)if(!Arrays.equals(normalize(working(path(root,p))),normalize(original(p))))throw new IOException("Working tree conflict");
        for(var row:rows){
            String p=text(row,"path");byte[] a=working(path(root,p)),b=changes.get(p);
            if(!Arrays.equals(normalize(a),normalize(original(p))))throw new IOException("Concurrent edit");
            if(a!=null){atomic(folder.resolve("before").resolve(p),a);if(b!=null&&utf8(a).contains("\r\n"))b=utf8(b).replace("\r\n","\n").replace("\n","\r\n").getBytes(StandardCharsets.UTF_8);}
            if(b!=null)atomic(folder.resolve("after").resolve(p),b);
            changes.put(p,b);row.put("before",sha(a));row.put("after",sha(b));
        }
        Path journal=folder.resolve("apply.json");json(journal,Map.of("state","applying","files",rows));
        for(var row:rows){
            String p=text(row,"path");Path target=path(root,p);
            if(!Objects.equals(sha(working(target)),row.get("before")))throw new IOException("Concurrent edit");
            if(changes.get(p)==null)Files.delete(target);else atomic(target,changes.get(p));
        }
        json(journal,Map.of("state","applied","files",rows));return rows.size();
    }
    static boolean recover(Path root,Path folder)throws Exception{
        Path journal=folder.resolve("apply.json");if(!Files.isRegularFile(journal))return true;
        Map<?,?> record=readJson(journal);if(!"applying".equals(record.get("state")))return true;
        List<?> rows=list(record.get("files"));
        for(Object item:rows){
            var row=map(item);String p=text(row,"path");String current=sha(working(path(root,p)));
            if(!Objects.equals(current,row.get("before"))&&!Objects.equals(current,row.get("after")))return false;
            if(row.get("before")!=null&&!Objects.equals(sha(bounded(folder.resolve("before").resolve(p),MAX_FILE)),row.get("before")))return false;
        }
        for(int i=rows.size()-1;i>=0;i--){
            var row=map(rows.get(i));String p=text(row,"path");Path target=path(root,p);String current=sha(working(target));
            if(Objects.equals(current,row.get("before")))continue;
            if(!Objects.equals(current,row.get("after")))return false;
            if(row.get("before")==null)Files.delete(target);else atomic(target,bounded(folder.resolve("before").resolve(p),MAX_FILE));
        }
        json(journal,Map.of("state","rolled-back","files",rows));return true;
    }
    static void removeTree(Path p)throws IOException{
        try(var paths=Files.walk(p)){for(Path child:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(child);}
    }
    static String compiler(String configured){
        if(configured!=null&&!configured.isBlank())return configured;
        Path java=Path.of(System.getProperty("java.home"),"bin",System.getProperty("os.name").startsWith("Windows")?"javac.exe":"javac");
        return Files.isRegularFile(java)?java.toString():"javac";
    }
    static Map<String,Object> compile(Path source,Path lib,Path diagnostics,String compiler)throws Exception{return compile(source,lib,diagnostics,compiler,List.of());}
    static Map<String,Object> compile(Path source,Path lib,Path diagnostics,String compiler,List<String> targets)throws Exception{
        Path stage=Files.createTempDirectory("ant-javac-");
        try{
            List<Path> sources=new ArrayList<>();
            for(String dir:List.of("java/src","java/tests")){
                Path p=source.resolve(dir);
                if(Files.isDirectory(p))try(var paths=Files.walk(p)){sources.addAll(paths.filter(x->Files.isRegularFile(x,LinkOption.NOFOLLOW_LINKS)&&x.toString().endsWith(".java")).sorted().toList());}
            }
            if(!targets.isEmpty())sources.removeIf(p->!targets.contains(source.relativize(p).toString().replace('\\','/')));
            if(sources.isEmpty())return Map.of("status","blocked","check","javac","reason","No Java sources");
            if(targets.isEmpty()&&Files.isRegularFile(source.resolve("java/src/genefallnative/GenefallNative.java"))&&
                !Files.isRegularFile(lib.resolve("lwjgl.jar")))return Map.of("status","blocked","check","javac","reason","Local graphics jars missing");
            List<String> lines=new ArrayList<>();
            for(Path p:sources)lines.add("\""+p.toAbsolutePath().toString().replace('\\','/').replace("\"","\\\"")+"\"");
            Path args=stage.resolve("sources.txt");Files.write(args,lines,StandardCharsets.UTF_8);
            Path classes=stage.resolve("classes");Files.createDirectories(classes);
            Command result;
            try{result=command(source,List.of(compiler(compiler),"--release","17","-proc:none","-encoding","UTF-8",
                "-classpath",lib.toAbsolutePath()+File.separator+"*","-sourcepath",source.resolve("java/src")+File.pathSeparator+source.resolve("java/tests"),"-d",classes.toString(),"@"+args),120,2*1024*1024);}
            catch(IOException e){return Map.of("status","blocked","check","javac","reason","Compiler unavailable, output limit, or timeout");}
            atomic(diagnostics,result.output());
            String detail=new String(result.output(),StandardCharsets.UTF_8).replace(source.toString(),"<source>");
            return Map.of("status",result.code()==0?"passed":"failed","check","javac","mode",targets.isEmpty()?"full":"targeted","sources",sources.size(),"diagnostics",detail.substring(0,Math.min(12000,detail.length())));
        }finally{removeTree(stage);}
    }
    public Map<String,Object> verify(String compiler)throws Exception{return verify(compiler,this);}
    Map<String,Object> verify(String compiler,Object checkoutLock)throws Exception{
        for(var row:manifest()){
            String p=text(row,"path");byte[] b=changes.get(p);
            if(b!=null&&p.endsWith(".xml")){
                var f=javax.xml.parsers.DocumentBuilderFactory.newInstance();
                f.setFeature("http://apache.org/xml/features/disallow-doctype-decl",true);
                f.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_DTD,"");f.setAttribute(javax.xml.XMLConstants.ACCESS_EXTERNAL_SCHEMA,"");
                f.newDocumentBuilder().parse(new ByteArrayInputStream(b));
            }
        }
        if(changes.keySet().stream().noneMatch(p->p.endsWith(".java")))return Map.of("status","passed","check","structural-only");
        if(live)return verifyLive(compiler,compileTargets(),checkoutLock);
        Path stage=Files.createTempDirectory(folder,"compile-");
        try{
            Map<String,String> all=compilerInventory(root,revision);
            Set<String> names=new TreeSet<>(all.keySet());names.addAll(changes.keySet());long bytes=0;
            for(String p:names)if(javaSource(p)){
                byte[] data=changes.containsKey(p)?changes.get(p):committedBytes(root,all.get(p));if(data==null)continue;
                bytes+=data.length;if(bytes>MAX_STAGE)throw new IOException("Compiler snapshot cap");
                atomic(stage.resolve(p),data);
            }
            return compile(stage,root.resolve("lib"),folder.resolve("javac.txt"),compiler);
        }finally{removeTree(stage);}
    }
    static Map<String,byte[]> workingJava(Path root)throws Exception{
        Map<String,byte[]> out=new TreeMap<>();long total=0;
        for(String dir:List.of("java/src","java/tests")){
            Path folder=root.resolve(dir);
            if(!Files.exists(folder,LinkOption.NOFOLLOW_LINKS))continue;
            if(Files.isSymbolicLink(folder)||!folder.toRealPath().startsWith(root))throw new IOException("Unsafe Java directory");
            try(var paths=Files.walk(folder)){
                for(Path file:paths.filter(p->p.toString().endsWith(".java")).sorted().toList()){
                    String name=root.relativize(file).toString().replace('\\','/');
                    Path checked=checkedPath(root,name,true);
                    byte[] data=bounded(checked,MAX_FILE);
                    total+=data.length;if(total>MAX_STAGE)throw new IOException("Working Java snapshot cap");
                    out.put(name,data);
                }
            }
        }
        return out;
    }
    // Disposable isolated inputs need no per-file durable fsync/rename.
    static void writeCompilerSnapshot(Path stage,Map<String,byte[]> source)throws IOException{
        long total=0;
        for(var e:source.entrySet()){
            total+=e.getValue().length;if(total>MAX_STAGE)throw new IOException("Compiler snapshot cap");
            Path p=stage.resolve(compilerName(e.getKey()));
            Files.createDirectories(p.getParent());Files.write(p,e.getValue(),StandardOpenOption.CREATE_NEW);
        }
    }
    static Map<String,Object> compileWorking(Path root,Path diagnostics,String compiler,Object checkoutLock)throws Exception{
        Map<String,byte[]> sources;
        synchronized(checkoutLock){sources=workingJava(root);}
        Path stage=Files.createTempDirectory("ant-audit-");
        try{writeCompilerSnapshot(stage,sources);return compile(stage,root.resolve("lib"),diagnostics,compiler);}
        finally{removeTree(stage);}
    }
    static Map<String,String> hashes(Map<String,byte[]> source){
        Map<String,String> result=new TreeMap<>();
        source.forEach((p,b)->result.put(p,sha(b)));return result;
    }
    // Final integration checks the actual combined local sources, not only HEAD.
    // Existing changes in other files are compiler inputs, never model context.
    public Map<String,Object> applyVerified(String compiler)throws Exception{return applyVerified(compiler,this);}
    Map<String,Object> applyVerified(String compiler,Object checkoutLock)throws Exception{return applyVerified(compiler,checkoutLock,Map.of());}
    Map<String,Object> applyVerified(String compiler,Object checkoutLock,Map<?,?> acceptance)throws Exception{
        if(changes.keySet().stream().noneMatch(AntWorkspace::javaSource)){
            synchronized(checkoutLock){return Map.of("status","applied","applied",apply());}
        }
        // Check touched/evidence paths before spending time compiling.
        Set<String> touched=new HashSet<>(evidence);touched.addAll(changes.keySet());
        for(String p:touched)if(!Arrays.equals(normalize(working(path(root,p))),normalize(original(p))))
            return Map.of("status","candidate","reason","Touched source changed; candidate retained");
        Map<String,byte[]> baseline;
        synchronized(checkoutLock){baseline=workingJava(root);}
        Map<String,String> before=hashes(baseline);
        Map<String,byte[]> combined=new TreeMap<>(baseline);
        for(var e:changes.entrySet())if(javaSource(e.getKey())){
            if(e.getValue()==null)combined.remove(e.getKey());else combined.put(e.getKey(),e.getValue());
        }
        long size=combined.values().stream().mapToLong(b->b.length).sum();
        if(size>MAX_STAGE)throw new IOException("Combined Java snapshot cap");
        Path stage=Files.createTempDirectory(folder,"integration-");
        try{
            writeCompilerSnapshot(stage,combined);
            Map<String,Object> check=compile(stage,root.resolve("lib"),folder.resolve("integration-javac.txt"),compiler,live?compileTargets():List.of());
            if(!"passed".equals(check.get("status")))return Map.of("status","candidate","reason","Combined local source did not compile","verification",check);
            if(AntAcceptance.required(acceptance)){
                check=AntAcceptance.merge(check,AntAcceptance.run(root,folder,acceptance,combined,compiler));
                if(!"passed".equals(check.get("status")))return Map.of("status","candidate","reason",String.valueOf(check.get("reason")),"verification",check);
            }
            synchronized(checkoutLock){
                if(!before.equals(hashes(workingJava(root))))return Map.of("status","candidate","reason","Local Java changed during verification");
                return Map.of("status","applied","applied",apply(),"verification",check);
            }
        }finally{removeTree(stage);}
    }

    // Independent new classes compile against the current source tree without
    // requiring unrelated modules to compile. Changes to existing classes or
    // deletions retain the full integration check to catch broken callers.
    List<String> compileTargets()throws Exception{
        List<String> targets=new ArrayList<>();
        for(var row:manifest()){
            String p=text(row,"path");if(!javaSource(p))continue;
            if(row.get("before")!=null||row.get("after")==null)return List.of();
            targets.add(p);
        }
        return targets;
    }
    Map<String,Object> verifyExisting(String compiler,List<String> required)throws Exception{return verifyExisting(compiler,required,this);}
    Map<String,Object> verifyExisting(String compiler,List<String> required,Object checkoutLock)throws Exception{
        return verifyLive(compiler,required.stream().filter(AntWorkspace::javaSource).toList(),checkoutLock);
    }
    Map<String,Object> verifyLive(String compiler)throws Exception{return verifyLive(compiler,compileTargets(),this);}
    Map<String,Object> verifyLive(String compiler,List<String> targets)throws Exception{return verifyLive(compiler,targets,this);}
    Map<String,Object> verifyLive(String compiler,List<String> targets,Object checkoutLock)throws Exception{
        Map<String,byte[]> combined;
        synchronized(checkoutLock){combined=workingJava(root);}
        for(var e:changes.entrySet())if(javaSource(e.getKey())){
            if(e.getValue()==null)combined.remove(e.getKey());else combined.put(e.getKey(),e.getValue());
        }
        Path stage=Files.createTempDirectory(folder,"targeted-");
        try{
            if(combined.values().stream().mapToLong(b->b.length).sum()>MAX_STAGE)throw new IOException("Compiler snapshot cap");
            writeCompilerSnapshot(stage,combined);
            return compile(stage,root.resolve("lib"),folder.resolve("javac.txt"),compiler,targets);
        }finally{removeTree(stage);}
    }

}
