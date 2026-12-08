package chatterbox;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.lang.reflect.*;
import java.util.function.Predicate;

/** Work-count regression against real index/query paths, not timing thresholds. */
public final class ArchiveSearchWorkTest {
    static void check(boolean ok,String why){if(!ok)throw new AssertionError(why);}
    static Object documents(Vault v)throws Exception{
        Field field=Vault.class.getDeclaredField("searchView");field.setAccessible(true);
        Object snapshot=field.get(v);Method accessor=snapshot.getClass().getDeclaredMethod("documents");
        accessor.setAccessible(true);return accessor.invoke(snapshot);
    }
    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("archive-search-work-");
        try{
            int count=256;
            for(int i=0;i<count;i++){
                String name=String.format(Locale.ROOT,"note-%03d.md",i);
                String body="# River note "+i+"\n"+(i%3==0?"River garden flows. ":"Garden by the river. ")+"water ".repeat(1+i%5)+"zephyr quartz. 🌱\n";
                Files.writeString(root.resolve(name),body);
            }
            Vault vault=new Vault(root);vault.reindex();
            Object initial=documents(vault);
            var all=vault.search("river garden",count,false);
            check(all.size()==count,"fixture covers every note");
            check(documents(vault)==initial,"first cold buckets reuse document map");
            vault.search("zephyr",4,false);
            check(documents(vault)==initial,"different cold bucket reuses document map");
            vault.warmSearchBuckets();
            check(documents(vault)==initial,"background warming reuses document map");
            AtomicInteger checks=new AtomicInteger();
            var top=vault.search("river garden",8,false,p->{checks.incrementAndGet();return true;});
            check(top.equals(all.subList(0,8)),"unchanged top eight rank/excerpts");
            check(checks.get()==8,"only eight scope checks, got "+checks.get());
            var blocked=new HashSet<String>();for(int i=0;i<12;i++)blocked.add(all.get(i).path());
            Predicate<String> allowed=p->!blocked.contains(p);
            checks.set(0);
            var filtered=vault.search("river garden",8,false,p->{checks.incrementAndGet();return allowed.test(p);});
            check(filtered.equals(all.stream().filter(h->allowed.test(h.path())).limit(8).toList()),"filtered ranking identical");
            check(checks.get()==20,"skip denied top candidates, got "+checks.get());
            checks.set(0);
            var nav=new ArchiveNavigation(vault,p->{checks.incrementAndGet();return allowed.test(p);});
            var matches=nav.search("river garden",8,false,1000);
            check(matches.stream().map(ArchiveNavigation.Match::hit).toList().equals(filtered),"actual navigation ranking");
            check(checks.get()==28,"bounded navigation eligibility plus evidence recheck, got "+checks.get());
            for(var m:matches){
                check(m.evidence().matches(Files.readString(root.resolve(m.hit().path()))),"exact source revision");
                check(!blocked.contains(m.hit().path()),"scope maintained");
            }
            checks.set(0);check(vault.search("river",0,false,p->{checks.incrementAndGet();return true;}).isEmpty()&&checks.get()==0,"zero limit");
            var before=vault.graphInput();String path=all.get(0).path();
            Files.writeString(root.resolve(path),"Different material: orchid.\n");
            vault.reconcileIndex();
            check(documents(vault)!=initial,"changed document publishes fresh map");
            check(before.texts().get(path).contains("River"),"old snapshot remains coherent");
            check(vault.search("orchid",8,false).get(0).path().equals(path),"changed note searchable");
            check(vault.search("river",count,false).stream().noneMatch(h->h.path().equals(path)),"old term removed");
            Object updated=documents(vault);vault.search("quartz",4,false);
            check(documents(vault)==updated,"new generation still reuses map");
            System.out.println("ArchiveSearchWorkTest passed: 256 matching notes, scope checks 256 -> 8 (all eligible), 256 -> 20 (12 denied), exact evidence");
        }finally{try(var walk=Files.walk(root)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    }
}
