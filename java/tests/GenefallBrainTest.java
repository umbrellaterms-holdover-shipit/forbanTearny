import capabilities.Genefall;
import capabilities.GenefallBrain;
import java.util.*;
import java.nio.file.*;
public final class GenefallBrainTest{
    static void check(boolean v,String s){if(!v)throw new AssertionError(s);}
    static float[] concat(float[] a,float[] b){float[] out=Arrays.copyOf(a,a.length+b.length);System.arraycopy(b,0,out,a.length,b.length);return out;}
    static float[] reference(GenefallBrain.Policy p,float[] input,float[] memory){
        float[] root=concat(input,memory),all=root;float[][] layers=new float[p.regions.size()][];
        for(int i=0;i<layers.length;i++){
            var n=p.regions.get(i);float[] in=n.parent()==-2?all:n.parent()<0?root:layers[n.parent()];
            if(n.extra()>=0)in=concat(in,layers[n.extra()]);
            float[] value=new float[n.width()];
            for(int k=0;k<value.length;k++){
                float v=0;for(int ch=0;ch<in.length;ch++)v+=in[ch]*p.weights[n.start()+ch*n.width()+k];
                v+=p.weights[n.start()+in.length*n.width()+k];
                value[k]=(float)switch(n.activation()){case "linear"->Math.max(-4,Math.min(4,v));case "sin"->Math.sin(v);case "relu"->Math.max(0,Math.min(4,v));case "sigmoid"->1/(1+Math.exp(-Math.max(-20,Math.min(20,v))));default->Math.tanh(v);};
            }
            layers[i]=value;if(i<layers.length-1)all=concat(all,value);
        }return layers[layers.length-1];
    }
    public static void main(String[] args)throws Exception{
        byte[] bytes=Genefall.starter();var body=GenefallBrain.grow(bytes);
        check(body.equals(GenefallBrain.grow(bytes)),"deterministic body");
        check(body.bones().size()>=3&&body.muscles().size()>=body.bones().size()-1,"connected body");
        Set<Integer> boneCounts=new HashSet<>(),muscleCounts=new HashSet<>();Set<GenefallBrain.Body> bodies=new HashSet<>();
        for(int k=0;k<32;k++){byte[] genome=bytes.clone();genome[genome.length-1-k%genome.length]^=(byte)(1<<(k%8));var v=GenefallBrain.grow(genome);bodies.add(v);boneCounts.add(v.bones().size());muscleCounts.add(v.muscles().size());check(v.equals(GenefallBrain.grow(genome)),"stable expression");check(v.muscles().size()<=64,"bounded channels");}
        check(bodies.size()>8&&boneCounts.size()>2&&muscleCounts.size()>2,"morphological diversity");
        check(body.bones().stream().map(GenefallBrain.Bone::center).distinct().count()==body.bones().size(),"distinct bones");
        var p=new GenefallBrain.Policy(bytes,24,body.muscles().size());float[] in=new float[24];
        var first=p.act(in);p.reset();check(Arrays.equals(first,p.act(in)),"state reset");
        // Compare the allocation-free path with an independent reference evaluator,
        // across recurrent steps and deliberately different input vectors.
        p.reset();float[] memory=new float[p.muscles],output=new float[p.muscles];
        for(int tick=0;tick<20;tick++){
            for(int k=0;k<in.length;k++)in[k]=(float)Math.sin(tick*.19+k*.71);
            float[] expected=reference(p,in,memory);p.actInto(in,output);
            check(Arrays.equals(expected,output),"dense/recurrent parity step "+tick);memory=expected;
        }
        float[] saved=output.clone();float[] copy=p.act(in);check(copy!=output&&Arrays.equals(output,saved),"caller output independent");
        var search=new GenefallBrain.Search(bytes,p);search.finish(1);float[] best=search.champion.clone();search.next();
        check(!Arrays.equals(best,p.weights),"mutation");search.finish(0);check(Arrays.equals(best,p.weights),"rollback");
        search.next();search.finish(Double.NaN);check(Arrays.equals(best,p.weights)&&search.accepted==0,"invalid trial rollback");
        search.next();search.finish(2);check(search.best==2&&search.accepted==1,"acceptance");
        Path tmp=Files.createTempFile("genefall-test-",".bin");try{GenefallBrain.save(tmp,bytes,search.champion);var read=GenefallBrain.load(tmp);check(Arrays.equals(bytes,read.genome())&&Arrays.equals(search.champion,read.weights()),"save reload");}finally{Files.deleteIfExists(tmp);}
        var graph=new ArrayList<>(p.specs());graph.add(new GenefallBrain.Spec(graph.size()-1,-1,8,"linear"));
        var edited=p.edited(bytes,graph,search.champion);
        check(edited.specs().equals(graph)&&edited.act(in).length==p.muscles,"editable graph");
        var oldRegion=p.regions.get(0);check(Arrays.equals(Arrays.copyOfRange(search.champion,0,(oldRegion.inputs()+1)*oldRegion.width()),Arrays.copyOfRange(edited.weights,0,(oldRegion.inputs()+1)*oldRegion.width())),"preserve compatible weights");
        try{new GenefallBrain.Policy(bytes,24,p.muscles,List.of(new GenefallBrain.Spec(0,-1,8,"tanh")));throw new AssertionError("cycle accepted");}catch(IllegalArgumentException expected){}
        Path custom=Files.createTempFile("genefall-graph-",".bin");try{GenefallBrain.save(custom,bytes,edited.weights,graph);var restored=GenefallBrain.load(custom);check(restored.graph().equals(graph)&&Arrays.equals(restored.weights(),edited.weights),"custom topology archive");}finally{Files.deleteIfExists(custom);}
        var conv=new GenefallBrain.Policy(bytes,1,1,List.of(new GenefallBrain.Spec(-1,-1,1,"linear",3)));
        Arrays.fill(conv.weights,0);conv.weights[2]=1; // previous tick, sensor channel
        conv.act(new float[]{.75f});check(conv.activity[0][0]==0,"causal history initially zero");
        conv.act(new float[]{.25f});check(conv.activity[0][0]==.75f,"Conv1D previous sample");
        conv.reset();conv.act(new float[]{.25f});check(conv.activity[0][0]==0,"convolution reset");
        byte[] mutant=GenefallBrain.bodyMutation(bytes,1);
        check(mutant!=null&&!Arrays.equals(bytes,mutant)&&!GenefallBrain.grow(mutant).equals(body),"anatomy mutation");
        check(Arrays.equals(mutant,GenefallBrain.bodyMutation(bytes,1)),"repeatable anatomy mutation");
        var oldBody=GenefallBrain.grow(bytes);var childBody=GenefallBrain.grow(mutant);
        var source=new GenefallBrain.Policy(bytes,GenefallBrain.sensorCount(oldBody),oldBody.muscles().size(),List.of(new GenefallBrain.Spec(-1,-1,4,"tanh",3),new GenefallBrain.Spec(0,-1,8,"linear")));
        for(int k=0;k<source.weights.length;k++)source.weights[k]=(k%127-63)/64f;
        var same=GenefallBrain.inherit(bytes,oldBody,oldBody,source,source.weights);
        check(Arrays.equals(same.policy().weights,source.weights)&&same.copiedWeights()==source.weights.length,"identical body keeps all weights");
        var next=GenefallBrain.inherit(mutant,oldBody,childBody,source,source.weights);
        check(next.policy().sensors==GenefallBrain.sensorCount(childBody)&&next.policy().muscles==childBody.muscles().size(),"resized interfaces");
        check(next.copiedWeights()>0&&next.policy().specs().equals(source.specs()),"partial inheritance");
        check(next.policy().act(new float[next.policy().sensors]).length==next.policy().muscles,"inherited policy runs");
        var map=GenefallBrain.correspond(oldBody,childBody);
        check(map.bones()[0]==0&&map.inputs()[8]==8,"invariant root channels");
        var r0=source.regions.get(0);var r1=next.policy().regions.get(0);
        for(int tap=0;tap<3;tap++)for(int ch=0;ch<r1.inputs();ch++)for(int k=0;k<r1.width();k++){
            float v=map.inputs()[ch]<0?0:map.signs()[ch]*source.weights[r0.start()+(tap*r0.inputs()+map.inputs()[ch])*r0.width()+k];
            check(v==next.policy().weights[r1.start()+(tap*r1.inputs()+ch)*r1.width()+k],"mapped temporal input");
        }
        var generated=GenefallBrain.randomGraph(bytes,8);
        check(generated.size()==8&&generated.equals(GenefallBrain.randomGraph(bytes,8)),"random graph draws reproducibly from supplied Keflex");
        var grown=GenefallBrain.growGraph(generated,mutant,3,0);check(grown.size()==11&&grown.subList(0,8).equals(generated),"append graph");
        var grownPolicy=new GenefallBrain.Policy(bytes,24,3,grown);for(int k=0;k<grownPolicy.weights.length;k++)grownPolicy.weights[k]=(k%251-125)/126f;
        var reduced=GenefallBrain.pruneGraph(grown,0);
        var reducedPolicy=grownPolicy.edited(bytes,reduced.graph(),grownPolicy.weights,reduced.oldIndices());
        check(reducedPolicy.specs().size()==10&&reducedPolicy.act(new float[24]).length==3,"prune rewires valid graph");
        int root=27,oldOffset=root+grown.get(0).width();var beforeMotor=grownPolicy.regions.get(grownPolicy.regions.size()-1);var afterMotor=reducedPolicy.regions.get(reducedPolicy.regions.size()-1);
        check(grownPolicy.weights[beforeMotor.start()+oldOffset*3]==reducedPolicy.weights[afterMotor.start()+root*3],"prune retains surviving actuator connections");
        var explicit=List.of(new GenefallBrain.Spec(-1,-1,1,"sensor"),new GenefallBrain.Spec(-1,-1,1,"sensor"),new GenefallBrain.Spec(0,-1,1,"muscle"),new GenefallBrain.Spec(1,-1,1,"muscle"));
        var routed=new GenefallBrain.Policy(bytes,4,4,explicit);
        check(Arrays.equals(routed.act(new float[]{.1f,.4f,.7f,.9f}),new float[]{.1f,.4f,.7f,.9f}),"independent sensor and muscle routing");
        var changed=new ArrayList<>(explicit);changed.set(2,new GenefallBrain.Spec(-1,-1,1,"muscle"));
        var detached=new GenefallBrain.Policy(bytes,4,4,changed);check(Arrays.equals(detached.act(new float[]{.1f,.4f,.7f,.9f}),new float[]{0,0,.7f,.9f}),"unwired muscles relaxed");
        var mixed=new GenefallBrain.Policy(bytes,4,2,List.of(new GenefallBrain.Spec(-1,-1,1,"sensor"),new GenefallBrain.Spec(-1,-1,1,"sensor"),new GenefallBrain.Spec(0,1,1,"muscle")));
        float[] mixedOut=mixed.act(new float[]{.2f,.4f,.6f,.8f});check(Math.abs(mixedOut[0]-.4f)<1e-6&&Math.abs(mixedOut[1]-.6f)<1e-6,"both incoming motor wires contribute");
        var outOfOrder=List.of(new GenefallBrain.Spec(2,-1,1,"muscle"),new GenefallBrain.Spec(-1,-1,1,"sensor"),new GenefallBrain.Spec(1,-1,1,"linear"));
        var explicitPolicy=new GenefallBrain.Policy(bytes,1,1,outOfOrder);explicitPolicy.weights[0]=1;check(explicitPolicy.act(new float[]{.35f})[0]==.35f,"arbitrary node placement order");
        var cyclic=new ArrayList<>(outOfOrder);cyclic.set(2,new GenefallBrain.Spec(3,-1,1,"linear"));cyclic.add(new GenefallBrain.Spec(2,-1,1,"linear"));
        try{new GenefallBrain.Policy(bytes,1,1,cyclic);throw new AssertionError("cycle accepted");}catch(IllegalArgumentException expected){}
        var muscle=body.muscles().get(0);check(GenefallBrain.tension(muscle,muscle.rest(),0,0)==0,"relaxed muscle");
        check(GenefallBrain.tension(muscle,muscle.rest(),0,.25)<GenefallBrain.tension(muscle,muscle.rest(),0,.75),"analog contraction");
        check(body.joints().size()==body.bones().size()-1,"physical joints");
        Path graphFile=Files.createTempFile("explicit-graph-",".gfl");try{GenefallBrain.save(graphFile,bytes,routed.weights,explicit);check(GenefallBrain.load(graphFile).graph().equals(explicit),"explicit graph archive");}finally{Files.deleteIfExists(graphFile);}
        // Multiple inputs preserve wire order; delay is independent of node order.
        var links=List.of(new GenefallBrain.Spec(-1,-1,1,"sensor"),new GenefallBrain.Spec(-1,-1,1,"sensor"),new GenefallBrain.Spec(-1,-1,1,"sensor"),
            new GenefallBrain.Spec(-1,-1,1,"linear").withWires(List.of(new GenefallBrain.Wire(0,false),new GenefallBrain.Wire(1,false),new GenefallBrain.Wire(2,false),new GenefallBrain.Wire(3,true))),
            new GenefallBrain.Spec(3,-1,1,"muscle"));
        var recurrent=new GenefallBrain.Policy(bytes,3,1,links);Arrays.fill(recurrent.weights,0);var rn=recurrent.regions.get(3);for(int k=0;k<3;k++)recurrent.weights[rn.start()+k]=.25f;recurrent.weights[rn.start()+3]=.5f;
        float[] stimulus={.4f,.4f,.4f};float v1=recurrent.act(stimulus)[0],v2=recurrent.act(stimulus)[0];
        check(Math.abs(v1-.3f)<1e-6&&Math.abs(v2-.45f)<1e-6,"three inputs plus delayed self feedback");
        recurrent.reset();check(Math.abs(recurrent.act(stimulus)[0]-v1)<1e-6,"delay reset");
        var rewired=new ArrayList<>(links);rewired.set(3,links.get(3).withWires(List.of(new GenefallBrain.Wire(2,false),new GenefallBrain.Wire(0,false),new GenefallBrain.Wire(1,false),new GenefallBrain.Wire(3,true))));
        recurrent.weights[rn.start()]=.1f;recurrent.weights[rn.start()+1]=.2f;recurrent.weights[rn.start()+2]=.3f;
        var reordered=recurrent.edited(bytes,rewired,recurrent.weights);int rs=reordered.regions.get(3).start();
        check(reordered.weights[rs]==.3f&&reordered.weights[rs+1]==.1f&&reordered.weights[rs+2]==.2f,"weights follow cable identity");
        Path feedbackFile=Files.createTempFile("feedback-",".gfl");try{GenefallBrain.save(feedbackFile,bytes,recurrent.weights,links);check(GenefallBrain.load(feedbackFile).graph().equals(links),"feedback archive");}finally{Files.deleteIfExists(feedbackFile);}
        for(int i=1;i<=24;i++){
            var generatedGraph=capabilities.GenefallGraph.random(bytes,i);boolean[] reaches=capabilities.GenefallGraph.reachesMotor(generatedGraph);
            for(boolean node:reaches)check(node,"random graph all nodes contribute structurally");
            var depths=capabilities.GenefallGraph.layoutDepth(generatedGraph);
            for(int j=0;j<generatedGraph.size();j++)for(var link:generatedGraph.get(j).wires())if(!link.delayed())check(depths[link.source()]<depths[j],"layout respects cable direction");
            var generatedPolicy=new GenefallBrain.Policy(bytes,24,3,generatedGraph);check(generatedPolicy.act(new float[24]).length==3,"random graph executable");
        }
        System.out.println("GenefallBrainTest passed");
    }
}
