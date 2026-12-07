package chatterbox;

import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import static chatterbox.Json.*;

/** Vault-scoped browsing service. Only deliberate opens can promote cached articles. */
final class WikipediaService implements AutoCloseable {
    static final String API="https://en.wikipedia.org/w/api.php",COMMONS="https://commons.wikimedia.org/w/api.php";
    static final int MAX_ARTICLE_BYTES=WikipediaHost.MAX_ARTICLE_BYTES,MAX_IMAGE_BYTES=WikipediaHost.MAX_IMAGE_BYTES,MAX_CACHE=12;
    static final long TTL=Duration.ofMinutes(10).toNanos();
    record Page(String title,long pageId,long revision,WikipediaMarkup.Result content){}
    record Opened(String path,String anchor,boolean cached){}
    record CacheEntry(Page page,long at){}
    private final Vault vault;
    private final WikipediaHost host;
    private final ThreadPoolExecutor worker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(24),r->{Thread t=new Thread(r,"chatter-wikipedia");t.setDaemon(true);return t;});
    private final ExecutorService randomWorker=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"chatter-wikipedia-random");t.setDaemon(true);return t;});
    private final ThreadPoolExecutor randomOpenWorker=new ThreadPoolExecutor(1,1,0,TimeUnit.MILLISECONDS,new ArrayBlockingQueue<>(8),r->{Thread t=new Thread(r,"chatter-wikipedia-open-random");t.setDaemon(true);return t;});
    private final ArrayBlockingQueue<Page> randomReady=new ArrayBlockingQueue<>(2);
    private final AtomicBoolean randomQueued=new AtomicBoolean();
    private volatile boolean randomPrefetch=true;
    private final Object requestGate=new Object();
    private final LinkedHashMap<String,CacheEntry> cache=new LinkedHashMap<>(16,.75f,true);
    private final Map<String,Long> attempted=new HashMap<>();
    private final AtomicBoolean prefetchQueued=new AtomicBoolean();
    private final Object promotion=new Object();
    private volatile boolean closed,prefetch;
    private long nextSpeculative;
    private long nextRequest;
    WikipediaService(Vault vault,WikipediaHost host){
        this.vault=Objects.requireNonNull(vault);this.host=Objects.requireNonNull(host);
        try{var settings=Json.read(vault.meta.resolve("wikipedia-settings.json"));prefetch=b(settings,"unmetered_prefetch");randomPrefetch=!Boolean.FALSE.equals(settings.get("random_prefetch"));}catch(Exception ignored){}
    }
    boolean prefetchEnabled(){return prefetch;}
    void setPrefetch(boolean enabled)throws IOException{
        Json.write(vault.meta.resolve("wikipedia-settings.json"),obj("unmetered_prefetch",enabled,"random_prefetch",randomPrefetch));prefetch=enabled;
    }
    void open(WikipediaLinks.Article article,Consumer<Opened> done,Consumer<Exception> failed){submit(()->openNow(article),done,failed);}
    boolean randomPrefetchEnabled(){return randomPrefetch;}
    int randomReadyCount(){return randomReady.size();}
    void setRandomPrefetch(boolean enabled)throws IOException{
        Json.write(vault.meta.resolve("wikipedia-settings.json"),obj("unmetered_prefetch",prefetch,"random_prefetch",enabled));
        randomPrefetch=enabled;if(!enabled)randomReady.clear();else warmRandom();
    }
    private Page fetchRandom()throws Exception{
        var result=request(API,"action=query&list=random&rnnamespace=0&rnlimit=1");
        String title=s(map(list(map(result.get("query")).get("random")).get(0)),"title");
        if(title.isBlank())throw new IOException("No random article returned");
        return fetch(title);
    }
    /** Prepare two text-only articles, outside the vault and outside the foreground queue. */
    void warmRandom(){
        if(closed||!host.available()||!randomPrefetch||randomReady.remainingCapacity()==0||!randomQueued.compareAndSet(false,true))return;
        try{randomWorker.execute(()->{
            try{
                if(host.metered())return;
                for(int i=0;i<2&&randomPrefetch&&!closed&&randomReady.remainingCapacity()>0;i++){
                    Page page=fetchRandom();
                    if(randomPrefetch&&!closed&&randomReady.stream().noneMatch(p->p.pageId()==page.pageId()))randomReady.offer(page);
                }
            }catch(Exception ignored){}finally{randomQueued.set(false);}
        });}catch(RejectedExecutionException ex){randomQueued.set(false);}
    }
    void random(Consumer<Opened> done,Consumer<Exception> failed){
        if(closed)return;
        Page prepared=randomReady.poll();
        // Separate from viewport prefetch, which may be waiting on the network.
        try{randomOpenWorker.execute(()->{
            try{
                Page page=prepared!=null?prepared:randomReady.poll();
                boolean cached=page!=null;if(page==null)page=fetchRandom();
                Opened opened=promoteRandom(page,cached);
                if(!closed)done.accept(opened);
            }catch(Exception ex){if(!closed)failed.accept(ex);}
            finally{warmRandom();}
        });}catch(RejectedExecutionException ex){if(!closed)failed.accept(new IOException("Wikipedia random browsing unavailable"));}
    }
    private Opened promoteRandom(Page page,boolean cached)throws Exception{
        synchronized(promotion){
            ensureOpen();var aliases=WikipediaLinks.aliases(vault.root);
            String path=aliases.getOrDefault("id:"+page.pageId(),WikipediaLinks.path(page.title()));
            if(!WikipediaLinks.safePath(path))throw new IOException("Invalid canonical article path");
            synchronized(vault){
                if(!Files.exists(vault.path(path)))vault.createUnindexed(path,renderText(page));
            }
            aliases.put(page.title(),path);aliases.put("id:"+page.pageId(),path);
            Json.write(WikipediaLinks.aliasesFile(vault.root),aliases);
            // The app's throttled index reconciliation will discover this new note.
            return new Opened(path,"",cached);
        }
    }
    private interface Task<T>{T run()throws Exception;}
    private <T> void submit(Task<T> action,Consumer<T> done,Consumer<Exception> failed){
        if(closed)return;
        try{worker.execute(()->{try{T result=action.run();if(!closed)done.accept(result);}catch(Exception ex){if(!closed)failed.accept(ex);}});}
        catch(RejectedExecutionException ex){if(!closed)failed.accept(new IOException("Too many pending Wikipedia requests; try again after they finish."));}
    }
    /** No recursion: caller supplies only the current visible reader viewport. */
    void prefetch(Collection<String> urls){
        if(closed||!host.available()||!prefetch||!worker.getQueue().isEmpty()||!prefetchQueued.compareAndSet(false,true))return;
        var titles=urls.stream().map(WikipediaLinks::article).filter(Objects::nonNull).map(WikipediaLinks.Article::title).distinct().limit(8).toList();
        if(titles.isEmpty()){prefetchQueued.set(false);return;}
        try{worker.execute(()->{
            try{
                long now=System.nanoTime();if(closed||!host.available()||!prefetch||now<nextSpeculative||!worker.getQueue().isEmpty()||host.metered())return;
                attempted.entrySet().removeIf(e->now-e.getValue()>TTL);
                cache.entrySet().removeIf(e->now-e.getValue().at()>TTL);
                var aliases=WikipediaLinks.aliases(vault.root);
                for(String title:titles){
                    if(closed||!host.available()||!prefetch||!worker.getQueue().isEmpty())break;
                    try{
                        if(local(title,aliases)!=null||getCached(title)!=null||attempted.containsKey(title))continue;
                    }catch(IOException ex){
                        // A local path lookup failed. Skip this speculative candidate.
                        continue;
                    }
                    attempted.put(title,now);if(attempted.size()>128)attempted.clear();
                    nextSpeculative=now+2_000_000_000L;
                    try{remember(title,fetch(title));}catch(Exception ignored){}
                    break; // at most one article per viewport polling cycle
                }
            }finally{prefetchQueued.set(false);}
        });}catch(RejectedExecutionException ex){prefetchQueued.set(false);}
    }
    void awaitIdle()throws Exception{long deadline=System.nanoTime()+30_000_000_000L;while(prefetchQueued.get()||worker.getActiveCount()!=0||!worker.getQueue().isEmpty()){if(System.nanoTime()>deadline)throw new TimeoutException("Wikipedia service not idle");Thread.sleep(10);}}
    private Page getCached(String title){
        CacheEntry entry=cache.get(title);if(entry==null)return null;
        if(System.nanoTime()-entry.at()>TTL){cache.remove(title);return null;}return entry.page();
    }
    private void remember(String requested,Page page){
        long now=System.nanoTime();cache.put(requested,new CacheEntry(page,now));cache.put(page.title(),new CacheEntry(page,now));
        while(cache.size()>MAX_CACHE)cache.remove(cache.keySet().iterator().next());
    }
    private String local(String title,Map<String,String> aliases)throws IOException{
        String path=aliases.getOrDefault(WikipediaLinks.normalize(title),WikipediaLinks.path(title));
        if(!WikipediaLinks.safePath(path))return null;
        return Files.isRegularFile(vault.path(path))?path:null;
    }
    private Opened openNow(WikipediaLinks.Article article)throws Exception{
        ensureOpen();String title=WikipediaLinks.normalize(article.title());
        if(WikipediaLinks.article(WikipediaLinks.url(title))==null)throw new IOException("Only English Wikipedia main-namespace articles are supported");
        Map<String,String> aliases=WikipediaLinks.aliases(vault.root);
        String existing=local(title,aliases);if(existing!=null)return new Opened(existing,article.anchor().replace('_',' '),true);
        Page page=getCached(title);boolean cached=page!=null;if(page==null){page=fetch(title);remember(title,page);}
        String path=aliases.getOrDefault("id:"+page.pageId(),WikipediaLinks.path(page.title()));
        if(!WikipediaLinks.safePath(path))throw new IOException("Invalid canonical article path");
        if(!Files.isRegularFile(vault.path(path))){
            String content=render(page,path);
            synchronized(promotion){
                ensureOpen();synchronized(vault){
                    if(!Files.exists(vault.path(path)))vault.create(path,content);
                }
            }
        }
        synchronized(promotion){
            ensureOpen();aliases=WikipediaLinks.aliases(vault.root);aliases.put(title,path);aliases.put(page.title(),path);aliases.put("id:"+page.pageId(),path);
            Json.write(WikipediaLinks.aliasesFile(vault.root),aliases);
        }
        return new Opened(path,article.anchor().replace('_',' '),cached);
    }
    private void ensureOpen()throws InterruptedIOException{if(closed||Thread.currentThread().isInterrupted())throw new InterruptedIOException("Wikipedia browsing closed");}
    /** Explicit scheduler-owned, text-only import. No prefetch or image transfer. */
    Opened importText(WikipediaLinks.Article article,boolean random)throws Exception{
        ensureOpen();
        if(!random){
            if(article==null||WikipediaLinks.article(WikipediaLinks.url(article.title()))==null)throw new IOException("Unsupported article");
            synchronized(promotion){
                String existing=local(article.title(),WikipediaLinks.aliases(vault.root));
                if(existing!=null)return new Opened(existing,article.anchor().replace('_',' '),true);
            }
        }
        Page page=random?fetchRandom():fetch(article.title());
        synchronized(promotion){
            ensureOpen();var aliases=WikipediaLinks.aliases(vault.root);
            String path=aliases.getOrDefault("id:"+page.pageId(),WikipediaLinks.path(page.title()));
            if(!WikipediaLinks.safePath(path))throw new IOException("Invalid canonical article path");
            synchronized(vault){
                ensureOpen();boolean existing=Files.isRegularFile(vault.path(path));
                if(!existing){
                    var before=new LinkedHashMap<String,String>();before.put(path,null);
                    vault.mutations.commitCompatible(MutationService.newId(),before,before,Map.of(path,renderText(page)),obj("action","wikipedia-text-import"));
                }
                // The Markdown note is the durable result. Alias updates are deliberately
                // omitted here; canonical links resolve via the existing path algorithm.
                return new Opened(path,random?"":article.anchor().replace('_',' '),existing);
            }
        }
    }
    private Page fetch(String title)throws Exception{
        return parsePage(request(API,"action=parse&redirects=1&prop=text%7Crevid&disableeditsection=1&disabletoc=1&page="+WikipediaLinks.encode(title)));
    }
    private Page parsePage(Map<String,Object> result)throws IOException{
        var parsed=map(result.get("parse"));String canonical=WikipediaLinks.normalize(s(parsed,"title"));
        long pageId=number(parsed,"pageid"),revision=number(parsed,"revid");
        if(WikipediaLinks.article(WikipediaLinks.url(canonical))==null||pageId<=0||revision<=0)throw new IOException("Unexpected Wikipedia page identity");
        String html=s(parsed,"text");if(html.isBlank())throw new IOException("Empty Wikipedia article");
        var content=host.convert(html);if(content.markdown().isBlank())throw new IOException("No readable article text");
        return new Page(canonical,pageId,revision,content);
    }
    void repair(String path,Consumer<Opened> done,Consumer<Exception> failed){
        submit(()->{
            if(!WikipediaLinks.safePath(path))throw new IOException("Select an imported Wikipedia note");
            String original=vault.read(path);
            var revision=java.util.regex.Pattern.compile("(?m)^Source: \\[Wikipedia article revision\\]\\(https://en\\.wikipedia\\.org/w/index\\.php\\?oldid=(\\d+)\\)").matcher(original);
            if(!revision.find())throw new IOException("No original Wikipedia revision attribution found; original kept.");
            Page page=parsePage(request(API,"action=parse&prop=text%7Crevid&disableeditsection=1&disabletoc=1&oldid="+revision.group(1)));
            if(!Long.toString(page.revision()).equals(revision.group(1)))throw new IOException("Wikipedia returned a different revision; original kept.");
            String clean=renderText(page);
            synchronized(promotion){
                ensureOpen();
                synchronized(vault){
                    if(!vault.read(path).equals(original))throw new IOException("Note changed during repair; original kept.");
                    Path backup=vault.meta.resolve("wikipedia-recovery").resolve(java.util.UUID.randomUUID()+".md");
                    Json.atomic(backup,original);
                    vault.save(path,clean,original);
                }
            }
            return new Opened(path,"",false);
        },done,failed);
    }
    private static long number(Map<String,Object> data,String key){return data.get(key) instanceof Number n?n.longValue():0;}
    private Map<String,Object> request(String endpoint,String params)throws Exception{
        ensureOpen();if(!host.available())throw new IOException("Wikipedia network unavailable in this host mode");long wait;
        synchronized(requestGate){long now=System.nanoTime();long reserved=Math.max(now,nextRequest);nextRequest=reserved+500_000_000L;wait=reserved-now;}
        if(wait>0)TimeUnit.NANOSECONDS.sleep(wait);ensureOpen();
        var result=map(Json.parse(new String(host.get(URI.create(endpoint+"?format=json&formatversion=2&maxlag=5&"+params),MAX_ARTICLE_BYTES),java.nio.charset.StandardCharsets.UTF_8)));
        if(result.containsKey("error")){var e=map(result.get("error"));throw new IOException("Wikipedia API: "+s(e,"code","request failed"));}
        return result;
    }
    private String render(Page page,String path)throws Exception{
        String source="https://en.wikipedia.org/w/index.php?oldid="+page.revision();
        String body=page.content().markdown();
        Map<String,Map<String,Object>> images=Map.of();
        if(host.imagesAvailable()&&!page.content().pictures().isEmpty()){
            try{
                String files=String.join("|",page.content().pictures().stream().map(WikipediaMarkup.Picture::file).distinct().toList());
                var result=request(COMMONS,"action=query&redirects=1&prop=imageinfo&iiprop=url%7Cmime%7Cextmetadata%7Csize&iiurlwidth=640&titles="+WikipediaLinks.encode(files));
                var found=new HashMap<String,Map<String,Object>>();
                for(Object raw:list(map(result.get("query")).get("pages"))){
                    var p=map(raw);if(p.get("imageinfo") instanceof List<?> info&&!info.isEmpty())found.put(s(p,"title").replace('_',' '),map(info.get(0)));
                }
                images=found;
            }catch(Exception ex){ensureOpen();}
        }
        int index=0;
        for(var picture:page.content().pictures()){
            String replacement="";
            try{var info=images.get(picture.file().replace('_',' '));if(info!=null)replacement=licensedImage(path,picture,info);}catch(Exception ex){ensureOpen();}
            body=body.replace("<!-- cb-image:"+(index++)+" -->",replacement);
        }
        return attributed(page,body);
    }
    private static String renderText(Page page){
        String body=page.content().markdown().replaceAll("<!-- cb-image:[0-9]+ -->","");
        return attributed(page,body);
    }
    private static String attributed(Page page,String body){
        String source="https://en.wikipedia.org/w/index.php?oldid="+page.revision();
        return "# "+WikipediaMarkup.escape(page.title())+"\n\n"+body+"\n\n---\n\n"
                +"Source: [Wikipedia article revision]("+source+") · [Contributors and history](https://en.wikipedia.org/w/index.php?title="+WikipediaLinks.encode(page.title())+"&action=history)\n\n"
                +"Text from Wikipedia contributors, [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Converted to Markdown; formatting and some content may be omitted. Images are separately attributed where included.\n";
    }
    private static String metadata(Map<String,Object> data,String key){
        Object raw=data.get(key);return raw instanceof Map<?,?>?s(map(raw),"value"):"";
    }
    private String licensedImage(String note,WikipediaMarkup.Picture picture,Map<String,Object> info)throws Exception{
        if(!(info.get("extmetadata") instanceof Map<?,?>))return "";
        var meta=map(info.get("extmetadata"));
        String license=metadata(meta,"LicenseShortName"),licenseUrl=metadata(meta,"LicenseUrl"),artist=host.plain(metadata(meta,"Artist"));
        String normalized=license.toUpperCase(Locale.ROOT);
        boolean creative=normalized.matches("CC BY(?:-SA)? [1-4]\\.0(?: [A-Z]{2,8})?");
        boolean zero=normalized.equals("CC0")||normalized.equals("CC0 1.0");
        boolean publicDomain=normalized.equals("PUBLIC DOMAIN");
        if(!creative&&!zero&&!publicDomain)return "";
        if(!publicDomain&&(!licenseUrl.startsWith("https://creativecommons.org/")&&!licenseUrl.startsWith("http://creativecommons.org/")))return "";
        if(creative&&artist.isBlank())return "";
        if(!metadata(meta,"Restrictions").isBlank())return "";
        String url=s(info,"thumburl");if(url.isBlank()||!WikipediaHost.uploadUri(URI.create(url)))return "";
        String source=s(info,"descriptionurl");URI sourceUri=URI.create(source);
        if(!"https".equals(sourceUri.getScheme())||!"commons.wikimedia.org".equals(sourceUri.getHost())||sourceUri.getRawUserInfo()!=null||sourceUri.getPort()!=-1)return "";
        byte[] bytes=host.get(URI.create(url),MAX_IMAGE_BYTES);
        String ext=host.imageExtension(bytes);if(ext.isBlank())return "";
        String rel="Wikipedia/assets/"+Vault.hash(url).substring(0,32)+"."+ext;
        synchronized(promotion){
            ensureOpen();Path file=safeAttachment(rel);
            if(!Files.exists(file)){
                Files.createDirectories(file.getParent());Path tmp=Files.createTempFile(file.getParent(),".wiki-",".tmp");
                try{Files.write(tmp,bytes);try{Files.move(tmp,file,StandardCopyOption.ATOMIC_MOVE);}catch(FileAlreadyExistsException ignored){}}
                finally{Files.deleteIfExists(tmp);}
            }
        }
        String link=Vault.markdownLink(note,rel,picture.alt());
        String attribution=(artist.isBlank()?"":WikipediaMarkup.escape(artist)+" · ")+WikipediaMarkup.escape(license);
        if(!licenseUrl.isBlank()&&licenseUrl.contains("creativecommons.org/"))attribution+=" · [License]("+WikipediaLinks.href(licenseUrl)+")";
        return "!"+link+"\n\nImage: [Wikimedia Commons file]("+source.replace("(","%28").replace(")","%29")+") · "+attribution+"\n\n";
    }
    private Path safeAttachment(String rel)throws IOException{
        Path path=vault.root.resolve(rel).normalize();
        if(!path.startsWith(vault.root.resolve("Wikipedia/assets")))throw new IOException("Invalid attachment path");
        for(Path p=path;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p)||(Files.exists(p)&&!p.toRealPath().startsWith(vault.root)))throw new IOException("Unsafe attachment path");
        return path;
    }
    @Override public void close(){
        closed=true;worker.shutdownNow();randomWorker.shutdownNow();randomOpenWorker.shutdownNow();randomReady.clear();
        synchronized(promotion){/* no further promotion after close returns */}
        Shutdown.drain(worker,5,"Wikipedia prefetch");Shutdown.drain(randomWorker,5,"Wikipedia random");Shutdown.drain(randomOpenWorker,5,"Wikipedia open");
    }
}
