package capabilities;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.regex.Pattern;
import java.util.function.BooleanSupplier;

/** Reusable bridge between a word geometry and lexical corpus retrieval. */
public final class CorpusExploration {
    private CorpusExploration(){}
    private static final Pattern WORD=Pattern.compile("[\\p{L}][\\p{L}\\p{M}]{1,39}");
    private static final Set<String> COMMON=Set.of("the","and","for","that","with","this","from","you","your","are","was","were","have","has","had","not","but","all","can","will","would","could","should","what","when","where","which","there","their","they","them","then","into","out","about","been","being","also","just","some","more","than","its","our","who","how","very","only","such","other","one","two","use","using","is","in","of","on","to","as","at","it","or","be","by","an","if","we","so","do","me","my","he","she");
    /** Actual words from a passage, not generated synonyms. */
    public static List<String> passageWords(String body,int limit){
        Map<String,Integer> counts=new LinkedHashMap<>();
        var m=WORD.matcher(body.toLowerCase(Locale.ROOT));
        while(m.find()){
            String word=m.group();
            if(!COMMON.contains(word))counts.merge(word,1,Integer::sum);
        }
        return counts.entrySet().stream().sorted(Comparator.<Map.Entry<String,Integer>>comparingInt(Map.Entry::getValue)
            .reversed().thenComparing(Map.Entry::getKey)).limit(Math.max(0,Math.min(32,limit))).map(Map.Entry::getKey).toList();
    }
    /** NativeKeflex's text ingestion ceiling, without splitting UTF-8 code points. */
    public static String feedText(String body){
        if(body.getBytes(StandardCharsets.UTF_8).length<=8192)return body;
        int at=0,bytes=0;
        while(at<body.length()){
            int cp=body.codePointAt(at),length=cp<=0x7f?1:cp<=0x7ff?2:cp<=0xffff?3:4;
            if(bytes+length>8192)break;
            bytes+=length;at+=Character.charCount(cp);
        }
        return body.substring(0,at);
    }
    /** Each neighbor is searched independently; reciprocal-rank fusion rewards overlaps.
        This deliberately does NOT assert semantic similarity. */
    public static List<Map<String,Object>> neighborhood(KnowledgeSearch corpus,List<String> terms,int limit)throws IOException{
        return neighborhood(corpus,terms,limit,()->false);
    }
    public static List<Map<String,Object>> neighborhood(KnowledgeSearch corpus,List<String> terms,int limit,BooleanSupplier cancelled)throws IOException{
        int cap=Math.max(1,Math.min(40,limit));
        Map<String,Map<String,Object>> hits=new LinkedHashMap<>();
        Map<String,Double> scores=new HashMap<>();
        Map<String,List<String>> matched=new HashMap<>();
        for(String raw:new LinkedHashSet<>(terms).stream().limit(3).toList()){
            String term=raw.strip().replace("\"","");if(term.isBlank())continue;
            var results=corpus.search("\""+term+"\"",cap,cancelled);
            for(int i=0;i<results.size();i++){
                Map<String,Object> hit=results.get(i);String id=String.valueOf(hit.get("id"));
                hits.putIfAbsent(id,hit);scores.merge(id,1.0/(60+i+1),Double::sum);
                matched.computeIfAbsent(id,k->new ArrayList<>()).add(term);
            }
        }
        return hits.keySet().stream().sorted(Comparator.<String>comparingDouble(scores::get).reversed()).limit(cap).map(id->{
            Map<String,Object> result=new LinkedHashMap<>(hits.get(id));
            result.put("matched",String.join(" · ",matched.get(id)));return result;
        }).toList();
    }
}
