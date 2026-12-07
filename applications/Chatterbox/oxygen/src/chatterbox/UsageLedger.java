package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import static chatterbox.Json.*;

final class UsageLedger {
    final Path file;
    UsageLedger(Path f){file=f;}
    synchronized void append(Map<String,Object> row)throws IOException{row.put("time",Instant.now().toString());Files.createDirectories(file.getParent());PortableFiles.writeString(file,stringify(row)+"\n",StandardOpenOption.CREATE,StandardOpenOption.APPEND);}
    void begin(String id)throws IOException{append(obj("type","begin","wander",id));}
    void end(String id,String outcome)throws IOException{append(obj("type","end","wander",id,"outcome",outcome));}
    void call(String id,String phase,String requested,Map<String,Object> response,long millis,ModelCatalog catalog)throws IOException{
        var u=response.get("usage") instanceof Map<?,?>?map(response.get("usage")):obj();String actual=s(response,"model",requested);var m=catalog.model(actual);
        Double in=ModelCatalog.number(u.get("prompt_tokens")),out=ModelCatalog.number(u.get("completion_tokens")),reported=ModelCatalog.number(u.get("cost"));
        Double estimate=in!=null&&out!=null&&m.input()!=null&&m.output()!=null?(in*m.input()+out*m.output())/1_000_000:null;
        append(obj("type","request","wander",id,"phase",phase,"requested_model",requested,"model",actual,"generation_id",s(response,"id"),"input_tokens",in,"output_tokens",out,"reported_cost_usd",reported,"estimated_cost_usd",estimate,"input_usd_per_million",m.input(),"output_usd_per_million",m.output(),"elapsed_ms",millis));
    }
    record Stats(int complete,int accepted,int priced,double total,double averageInput,double averageOutput,Double projected,int projectedSamples,int incomplete){}
    static final class Run {boolean started;String outcome="";List<Map<String,Object>> calls=new ArrayList<>();}
    synchronized Stats stats(ModelCatalog catalog,String model,String navigation,String novelty)throws IOException{
        var runs=new LinkedHashMap<String,Run>();if(Files.exists(file))try(var reader=Files.newBufferedReader(file)){String line;while((line=reader.readLine())!=null){try{var r=map(parse(line));String id=s(r,"wander");if(id.isBlank())continue;var run=runs.computeIfAbsent(id,k->new Run());switch(s(r,"type")){case "begin"->run.started=true;case "end"->run.outcome=s(r,"outcome");case "request"->run.calls.add(r);}}catch(IllegalArgumentException ignored){/* incomplete last record */}}}
        int complete=0,accepted=0,priced=0,projectedSamples=0,incomplete=0;double total=0,ins=0,outs=0,projectedTotal=0;int tokenSamples=0;
        for(Run run:runs.values()){if(!run.started||!Set.of("done","rejected").contains(run.outcome)||run.calls.isEmpty()){incomplete++;continue;}complete++;if(run.outcome.equals("done"))accepted++;
            double cost=0,pred=0,i=0,o=0;boolean known=true,predict=true,tokens=true;
            for(var r:run.calls){Double a=ModelCatalog.number(r.get("input_tokens")),b=ModelCatalog.number(r.get("output_tokens")),c=ModelCatalog.number(r.get("reported_cost_usd"));if(c==null)c=ModelCatalog.number(r.get("estimated_cost_usd"));if(c==null)known=false;else cost+=c;
                if(a==null||b==null){tokens=false;predict=false;continue;}i+=a;o+=b;String selected=s(r,"phase").equals("wander")&&!navigation.isBlank()?navigation:s(r,"phase").equals("novelty")&&!novelty.isBlank()?novelty:model;var m=catalog.model(selected);if(m.input()==null||m.output()==null)predict=false;else pred+=(a*m.input()+b*m.output())/1_000_000;
            }if(known){priced++;total+=cost;}if(tokens){tokenSamples++;ins+=i;outs+=o;}if(predict){projectedSamples++;projectedTotal+=pred;}
        }return new Stats(complete,accepted,priced,total,tokenSamples==0?0:ins/tokenSamples,tokenSamples==0?0:outs/tokenSamples,projectedSamples==0?null:projectedTotal/projectedSamples,projectedSamples,incomplete);
    }
}
