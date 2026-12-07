import capabilities.CorpusExploration;
import capabilities.NativeCorpus;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class CorpusExplorationTest {
    static void check(boolean v,String why){if(!v)throw new AssertionError(why);}
    public static void main(String[] args)throws Exception{
        check(CorpusExploration.passageWords("The river, river and ocean. Roots.",24).equals(List.of("river","ocean","roots")),"actual passage words");
        String longText="水🌊".repeat(3000);String bounded=CorpusExploration.feedText(longText);
        check(longText.startsWith(bounded)&&bounded.getBytes(StandardCharsets.UTF_8).length<=8192,"bounded UTF-8 prefix");
        check(!Character.isHighSurrogate(bounded.charAt(bounded.length()-1)),"complete code points");
        Path folder=Files.createTempDirectory("germarium-search");
        try{
            Path text=Files.createDirectory(folder.resolve("text"));
            Files.writeString(text.resolve("a.txt"),"river water");
            Files.writeString(text.resolve("b.txt"),"river");
            Files.writeString(text.resolve("c.txt"),"water");
            var corpus=new NativeCorpus(folder.resolve("index"));
            corpus.scan(text,m->{},()->false);
            var matches=CorpusExploration.neighborhood(corpus,List.of("river","water"),30);
            check(matches.size()==3,"union of lexical matches");
            check(matches.get(0).get("matched").equals("river · water"),"overlapping result first");
            check(corpus.passage(matches.get(0).get("id")).get("body").equals("river water"),"result provenance");
        }finally{try(var paths=Files.walk(folder)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("Corpus exploration tests passed");
    }
}
