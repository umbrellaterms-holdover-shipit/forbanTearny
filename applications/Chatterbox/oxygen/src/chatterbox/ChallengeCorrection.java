package chatterbox;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Human-only approval boundary. Existing mutation journal is the sole write authority. */
final class ChallengeCorrection {
    private final Vault vault;
    ChallengeCorrection(Vault vault){this.vault=vault;}
    record Preview(String proposal,String report,String digest,String mutation,String status,
                   EvidencePassage claim,String replacement,List<EvidencePassage> evidence,String rationale,String uncertainty){}
    private record Proposal(Preview preview,Map<String,String> readSet){}
    private static String mutation(String proposal){return UUID.nameUUIDFromBytes(("challenge-correction-v1:"+proposal).getBytes(StandardCharsets.UTF_8)).toString();}
    private static String digest(String proposal,String report,Map<String,Object> review,String reportRevision){
        return Vault.hash(stringify(obj("version",1,"proposal",proposal,"report",report,"report_revision",reportRevision,"review",review)));
    }
    private Map<String,Object> journal(String id)throws IOException{
        if(!id.matches("(?:[0-9]+-)?[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"))throw new IOException("Invalid review journal ID");
        Path path=vault.meta.resolve("ant-remodel").resolve(id+".json");
        for(Path p=path;!p.equals(vault.root);p=p.getParent())if(Files.isSymbolicLink(p))throw new IOException("Linked journal excluded");
        if(!Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)||Files.size(path)>2_000_000)throw new IOException("Review journal unavailable or too large");
        try(var stream=Files.newInputStream(path,LinkOption.NOFOLLOW_LINKS)){
            byte[] bytes=stream.readNBytes(2_000_001);if(bytes.length>2_000_000)throw new IOException("Review journal too large");
            var row=map(parse(StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()));
            if(n(row,"version",0)!=2||!id.equals(s(row,"id")))throw new IOException("Review journal identity mismatch");
            return row;
        }catch(IllegalArgumentException ex){throw new IOException("Invalid review journal",ex);}
    }
    private static boolean plain(String text){
        return !text.isBlank()&&text.codePoints().noneMatch(c->Character.isISOControl(c)||"[]<>#*~_\\|".indexOf(c)>=0||c==96)
            &&!text.startsWith("!")&&!text.startsWith(">")&&!text.startsWith("-")&&!text.startsWith("+");
    }
    private String revised(EvidencePassage claim,String raw,String replacement)throws IOException{
        if(!claim.matches(raw)||!plain(claim.text())||!plain(replacement)||replacement.length()>1500||replacement.equals(claim.text()))
            throw new IOException("Correction must replace an exact plain-text claim with plain text");
        if(claim.path().startsWith("Chats/")||claim.path().startsWith("Investigations/Activities/")||claim.path().startsWith("Prompts/")||
           raw.contains("<!-- cb-extract-v")||!AntExtract.closedFences(raw))throw new IOException("Protected structured source; manual editing required");
        // Restrict correction to one ordinary prose line, not a heading, list, code or link.
        int start=raw.lastIndexOf('\n',Math.max(-1,claim.start()-1))+1,end=raw.indexOf('\n',claim.end());
        if(end<0)end=raw.length();
        String line=raw.substring(start,end).stripTrailing();
        String masked=DocumentGraph.maskFences(raw);
        if(!masked.substring(claim.start(),claim.end()).equals(claim.text())||!plain(line)||line.startsWith("    ")||
           line.matches("^\\s*\\d+[.)] .*"))throw new IOException("Claim belongs to structured Markdown; manual editing required");
        return raw.substring(0,claim.start())+replacement+raw.substring(claim.end());
    }
    private Proposal load(String proposal,String report)throws IOException{
        var row=journal(proposal);
        if(!s(row,"state").equals("applied")||!s(row,"action").equals("challenge-review"))throw new IOException("Review publication is not applied");
        try{
            var metadata=map(row.get("metadata"));var review=map(metadata.get("challenge_v1"));
            if(n(review,"version",0)!=1||!s(review,"correction_status").equals("proposed_not_authorized"))throw new IOException("No correction proposed");
            var before=MutationService.texts(row.get("before"));var after=MutationService.texts(row.get("after"));
            String expectedReport=after.get(report);
            if(after.size()!=1||!before.containsKey(report)||before.get(report)!=null||expectedReport==null||
               !report.startsWith("Investigations/Activities/")||!vault.rel(vault.path(report)).equals(report))
                throw new IOException("Proposal does not belong to this review document");
            var claim=EvidencePassage.fromJson(review.get("claim"));
            String replacement=s(review,"replacement"),id=mutation(proposal);
            var evidence=new ArrayList<EvidencePassage>();
            for(Object item:list(review.get("evidence")))evidence.add(EvidencePassage.fromJson(map(item).get("passage")));
            String hash=digest(proposal,report,review,Vault.hash(expectedReport));
            String state=vault.mutations.state(id);
            var preview=new Preview(proposal,report,hash,id,state,claim,replacement,List.copyOf(evidence),s(review,"rationale"),s(review,"uncertainty"));
            if(!state.equals("missing"))return new Proposal(preview,Map.of());
            var readSet=new LinkedHashMap<String,String>();
            String actualReport=vault.read(report);
            if(!expectedReport.equals(actualReport))throw new IOException("Review document changed; regenerate proposal");
            readSet.put(report,actualReport);
            var all=new ArrayList<EvidencePassage>();all.add(claim);all.addAll(evidence);
            for(var e:all){
                if(e.code()||!ArchiveNavigation.all(vault).eligible(e.path()))throw new IOException("Review evidence outside vault scope");
                String raw=readSet.get(e.path());if(raw==null){raw=vault.read(e.path());readSet.put(e.path(),raw);}
                if(!e.matches(raw))throw new IOException("Review evidence changed; rereview required");
            }
            revised(claim,readSet.get(claim.path()),replacement);
            return new Proposal(preview,readSet);
        }catch(IllegalArgumentException ex){throw new IOException("Malformed review metadata",ex);}
    }
    Preview preview(String proposal,String report)throws IOException{
        synchronized(vault){vault.mutations.requireHealthy();return load(proposal,report).preview();}
    }
    String approve(String conversation,String proposal,String report,String expectedDigest,boolean confirmed)throws IOException{
        if(!confirmed||!ChatStore.valid(conversation))throw new IOException("Explicit human confirmation required");
        synchronized(vault){
            vault.mutations.requireHealthy();var p=load(proposal,report);var view=p.preview();
            if(!view.digest().equals(expectedDigest))throw new IOException("Reviewed proposal digest changed");
            var metadata=obj("action","challenge-correction","proposal",proposal,"report",report,"review_digest",view.digest(),
                             "conversation",conversation,"authorization","explicit-human-confirmation");
            if(view.status().equals("applied")){
                if(!vault.mutations.replicationReceipt(view.mutation(),metadata).equals("applied"))throw new IOException("Correction receipt mismatch");
                return view.mutation();
            }
            if(!view.status().equals("missing"))throw new IOException("Correction already resolved or requires fresh review: "+view.status());
            var claim=view.claim();String raw=p.readSet().get(claim.path()),next=revised(claim,raw,view.replacement());
            return vault.mutations.commit(view.mutation(),p.readSet(),Map.of(claim.path(),raw),Map.of(claim.path(),next),metadata);
        }
    }
}
