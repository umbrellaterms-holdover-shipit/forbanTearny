package chatterbox;

import java.io.IOException;
import java.util.*;
import static chatterbox.Json.*;

/** Evidence-bound review, not an adjudicator of truth or authority to edit a source. */
final class ChallengeReview {
    static final Set<String> VERDICTS=Set.of("supported","contradicted","uncertain","unsupported");
    static final Set<String> RELATIONS=Set.of("supports","contradicts","context");
    interface Lookup{EvidencePassage get(String id)throws IOException;}
    record Citation(String relation,EvidencePassage passage){}
    record Review(String title,String verdict,EvidencePassage claim,List<Citation> evidence,
                  String rationale,String uncertainty,String replacement,List<String> searches){
        Map<String,Object> json(){
            return obj("version",1,"title",title,"verdict",verdict,"claim",claim.json(),
                "evidence",evidence.stream().map(c->obj("relation",c.relation(),"passage",c.passage().json())).toList(),
                "rationale",rationale,"uncertainty",uncertainty,"replacement",replacement,"searches",searches,
                "correction_status",replacement.isBlank()?"none":"proposed_not_authorized");
        }
    }
    private static String field(Map<String,Object> row,String key,int max,boolean optional)throws IOException{
        if(optional&&!row.containsKey(key))return "";
        if(!(row.get(key) instanceof String value)||value.length()>max||!optional&&value.isBlank())throw new IOException("Invalid review field: "+key);
        return value;
    }
    private static EvidencePassage quote(Object raw,Lookup lookup)throws IOException{
        if(!(raw instanceof Map<?,?>))throw new IOException("Expected evidence quotation object");
        var row=map(raw);var e=lookup.get(field(row,"id",64,false));
        String q=field(row,"quote",500,false);int at=e.text().indexOf(q),end=at+q.length();
        if(e.code()||at<0||e.text().indexOf(q,at+1)>=0||!AntExtract.safeBoundary(e.text(),at)||!AntExtract.safeBoundary(e.text(),end))
            throw new IOException("Quotation must identify one exact occurrence in a selected vault passage");
        return new EvidencePassage(e.path(),e.revision(),e.start()+at,e.start()+end,e.total(),q,false);
    }
    static Review validate(Map<String,Object> command,Lookup lookup,List<String> searches)throws IOException{
        String title=field(command,"title",160,false),verdict=field(command,"verdict",30,false);
        if(title.contains("\r")||title.contains("\n")||!VERDICTS.contains(verdict))throw new IOException("Invalid challenge title or verdict");
        var claim=quote(command.get("claim"),lookup);
        String rationale=field(command,"rationale",3000,false),uncertainty=field(command,"uncertainty",2000,false);
        String replacement=field(command,"replacement",1500,true);
        if(replacement.equals(claim.text())||verdict.equals("supported")&&!replacement.isBlank())throw new IOException("A supported claim needs no correction");
        if(searches.isEmpty())throw new IOException("Search for potentially contrary evidence before reviewing");
        if(!(command.get("evidence") instanceof List<?> rows)||rows.size()>8)throw new IOException("Expected up to eight review citations");
        var citations=new ArrayList<Citation>();var unique=new HashSet<EvidencePassage>();
        boolean supports=false,contradicts=false;
        for(Object raw:rows){
            if(!(raw instanceof Map<?,?>))throw new IOException("Invalid review citation");
            String relation=field(map(raw),"relation",20,false);
            if(!RELATIONS.contains(relation))throw new IOException("Invalid evidence relation");
            var passage=quote(raw,lookup);
            if(passage.path().equals(claim.path())&&passage.revision().equals(claim.revision())&&passage.start()<claim.end()&&claim.start()<passage.end())
                throw new IOException("The claim cannot serve as its own evidence");
            if(!unique.add(passage))throw new IOException("Duplicate review citation");
            if(!passage.path().equals(claim.path())){
                supports|=relation.equals("supports");contradicts|=relation.equals("contradicts");
            }
            citations.add(new Citation(relation,passage));
        }
        if(verdict.equals("supported")&&(!supports||contradicts)||verdict.equals("contradicted")&&(!contradicts||supports)||
           verdict.equals("unsupported")&&(supports||contradicts))
            throw new IOException("Verdict is inconsistent with cited evidence relations; use uncertain for unresolved conflict");
        return new Review(title,verdict,claim,List.copyOf(citations),rationale,uncertainty,replacement,List.copyOf(searches));
    }
    static List<EvidencePassage> passages(Review review){
        var out=new ArrayList<EvidencePassage>();out.add(review.claim());
        for(var e:review.evidence())out.add(e.passage());return List.copyOf(out);
    }
    private static String literal(String text){
        return Vault.html(text).replace("[","&#91;").replace("]","&#93;").replace("#","&#35;").replace("\u0060","&#96;");
    }
    private static void block(StringBuilder out,String text){
        for(String line:literal(text).split("\\R",-1))out.append("> ").append(line).append('\n');
        out.append('\n');
    }
    private static void cite(StringBuilder out,String report,EvidencePassage passage){
        out.append("Source: ").append(Vault.markdownLink(report,passage.path(),passage.path()))
            .append(" · revision ").append(passage.revision()).append(" · UTF-16 ").append(passage.start()).append("–").append(passage.end()).append("\n\n");
        block(out,passage.text());
    }
    static String render(String report,Review review){
        var out=new StringBuilder("# "+literal(review.title())+"\n\n_Generated challenge review; not human-reviewed. Evidence relations and verdict are model assessments, not verified truth._\n\n");
        out.append("## Assessment\n\n").append(switch(review.verdict()){
            case "supported"->"Supported by examined evidence; not proof.";
            case "contradicted"->"Contradictory evidence found; not a final adjudication.";
            case "unsupported"->"Insufficient supporting evidence in this bounded inquiry; not a claim of falsity.";
            default->"Uncertain or mixed evidence.";
        }).append("\n\n## Claim under review\n\n");
        cite(out,report,review.claim());
        out.append("## Interpretation\n\n");block(out,review.rationale());
        out.append("## Uncertainty and scope\n\n");block(out,review.uncertainty());
        out.append("Searches performed (not exhaustive):\n\n");for(String q:review.searches())block(out,q);
        out.append("## Examined evidence\n\n");
        for(var e:review.evidence()){out.append("### ").append(e.relation()).append("\n\n");cite(out,report,e.passage());}
        if(review.evidence().isEmpty())out.append("No independent quotation was cited.\n\n");
        if(!review.replacement().isBlank()){out.append("## Proposed correction (not authorized or applied at publication)\n\n");block(out,review.replacement());}
        return out.toString();
    }
}
