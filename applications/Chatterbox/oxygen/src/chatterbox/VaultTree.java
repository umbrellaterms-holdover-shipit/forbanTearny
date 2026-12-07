package chatterbox;
import java.util.*;

final class VaultTree {
    record Entry(String name,String path,boolean folder,List<Entry> children){}
    private static final class Branch {
        final String name,path; final TreeMap<String,Branch> folders=new TreeMap<>(String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder())); final List<Entry> notes=new ArrayList<>();
        Branch(String name,String path){this.name=name;this.path=path;}
        Entry entry(){var children=new ArrayList<Entry>();for(var b:folders.values())children.add(b.entry());notes.sort(Comparator.comparing(Entry::name,String.CASE_INSENSITIVE_ORDER).thenComparing(Entry::name));children.addAll(notes);return new Entry(name,path,true,List.copyOf(children));}
    }
    static Entry build(List<String> notes){var root=new Branch("Vault","");for(String path:notes){String[] parts=path.split("/");var parent=root;for(int i=0;i<parts.length-1;i++){String name=parts[i],full=parent.path.isEmpty()?name:parent.path+"/"+name;parent=parent.folders.computeIfAbsent(name,k->new Branch(name,full));}parent.notes.add(new Entry(parts[parts.length-1],path,false,List.of()));}return root.entry();}
}
