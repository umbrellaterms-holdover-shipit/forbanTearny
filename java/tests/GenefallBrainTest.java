import capabilities.Genefall;
import capabilities.GenefallBrain;
import java.util.*;
import java.nio.file.*;
public final class GenefallBrainTest{
    static void check(boolean v,String s){if(!v)throw new AssertionError(s);}
    public static void main(String[] args)throws Exception{
        byte[] bytes=Genefall.starter();var body=GenefallBrain.grow(bytes);
        check(body.equals(GenefallBrain.grow(bytes)),"deterministic body");
        check(body.bones().size()>=5&&body.muscles().size()==2*(body.bones().size()-1),"connected body");
        check(body.bones().stream().map(GenefallBrain.Bone::center).distinct().count()==body.bones().size(),"distinct bones");
        var p=new GenefallBrain.Policy(bytes,24,body.muscles().size());float[] in=new float[24];
        var first=p.act(in);p.reset();check(Arrays.equals(first,p.act(in)),"state reset");
        var search=new GenefallBrain.Search(bytes,p);search.finish(1);float[] best=search.champion.clone();search.next();
        check(!Arrays.equals(best,p.weights),"mutation");search.finish(0);check(Arrays.equals(best,p.weights),"rollback");
        search.next();search.finish(2);check(search.best==2&&search.accepted==1,"acceptance");
        Path tmp=Files.createTempFile("genefall-test-",".bin");try{GenefallBrain.save(tmp,bytes,search.champion);var read=GenefallBrain.load(tmp);check(Arrays.equals(bytes,read.genome())&&Arrays.equals(search.champion,read.weights()),"save reload");}finally{Files.deleteIfExists(tmp);}
        System.out.println("GenefallBrainTest passed");
    }
}
