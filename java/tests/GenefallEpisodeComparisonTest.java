package capabilities;
import java.util.*;
public final class GenefallEpisodeComparisonTest {
    public static void main(String[] args){
        var a=new GenefallEpisodeComparison.Episode("fixture",0,1,2,true);
        var b=new GenefallEpisodeComparison.Episode("fixture",0,3,4,true);
        var missing=new GenefallEpisodeComparison.Episode("missing",0,0,0,true);
        var result=GenefallEpisodeComparison.compare(List.of(a,missing),List.of(b));
        if(result.pairs().size()!=1||result.improved()!=1||result.unmatched()!=1||result.meanScoreDelta()!=2)throw new AssertionError();
        var incomplete=new GenefallEpisodeComparison.Episode("fixture",0,0,0,false);
        if(GenefallEpisodeComparison.compare(List.of(a),List.of(incomplete)).incomplete()!=1)throw new AssertionError();
        try{GenefallEpisodeComparison.compare(List.of(a,a),List.of(b));throw new AssertionError();}catch(IllegalArgumentException expected){}
        System.out.println("GenefallEpisodeComparisonTest passed");
    }
}
