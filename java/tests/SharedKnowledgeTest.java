package chatterbox;

import capabilities.*;
import java.nio.file.*;
import java.util.*;
import java.util.regex.*;
import java.text.Normalizer;

public final class SharedKnowledgeTest {
    static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    public static void main(String[] args)throws Exception{
        String raw="# Ocean\r\nCafé, cafe\u0301, don't, 水, 🌱. River water flows.\r\n";
        var positioned=Vault.tokens(raw);var m=Pattern.compile("[\\p{L}\\p{N}]+(?:['’][\\p{L}\\p{N}]+)?").matcher(raw);
        int i=0;while(m.find()){
            var token=positioned.get(i);check(token.get("term").equals(m.group().toLowerCase(Locale.ROOT))&&token.get("start").equals(m.start())&&token.get("end").equals(m.end())&&token.get("position").equals(i),"original token positions");i++;
        }
        check(i==positioned.size(),"all positions");
        for(String input:List.of(raw,"İ ß CAFÉ", "x".repeat(129),"", "😀 aa\r\n bb")){
            String folded=Normalizer.normalize(input.toLowerCase(Locale.ROOT),Normalizer.Form.NFD).replaceAll("\\p{M}+","");
            var expected=new ArrayList<String>();var match=Pattern.compile("[\\p{L}\\p{N}\\p{M}]+").matcher(folded);
            while(match.find())if(match.group().length()<=128)expected.add(match.group());
            check(expected.equals(TextTokens.folded(input)),"folded legacy tokens");
        }
        String digest=java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        check(digest.equals(Vault.hash(raw))&&digest.equals(PortableHost.sha256(raw)),"existing revision identity");
        Path tmp=Files.createTempDirectory("shared-knowledge-");
        try{
            Path root=Files.createDirectory(tmp.resolve("notes"));Files.writeString(root.resolve("ocean.md"),raw);
            var vault=new Vault(root);vault.reindex();
            check(vault.search("river",10,false).stream().anyMatch(h->h.path().equals("ocean.md")),"real vault index search");
            var repo=new NativeCorpus(tmp.resolve("index"));repo.scan(root,m2->{},()->false);
            check(!repo.search("cafe",10).isEmpty()&&!repo.search("river",10).isEmpty(),"real corpus folded search");
            String quote="River water flows.";int start=raw.indexOf(quote);
            var evidence=EvidencePassage.of("ocean.md",vault.read("ocean.md"),digest,start,start+quote.length(),false);
            var anchor=AnchoredPassage.fromQuote(evidence.path(),raw,evidence.text());
            check(anchor.isUnique()&&anchor.startOffset()==evidence.start()&&anchor.endOffset()==evidence.end()&&anchor.sourceTextDigest().equals(evidence.revision()),"cross-app exact evidence");
            var material=PassageMaterial.of(evidence.text(),evidence.path(),evidence.revision());
            check(material.revisionDigest().equals(digest)&&material.originalText().equals(quote),"passage material provenance");
            check(evidence.matches(raw)&&!evidence.matches(raw.replace("Ocean","Water")),"same-length stale revision rejected");
            check(Files.readString(root.resolve("ocean.md")).equals(raw),"authoritative note untouched");
        }finally{try(var walk=Files.walk(tmp)){for(Path p:walk.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
        System.out.println("SharedKnowledgeTest passed");
    }
}
