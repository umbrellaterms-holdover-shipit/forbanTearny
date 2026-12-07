package genefallnative;

import capabilities.Genefall;
import capabilities.Genefall.*;
import capabilities.GenefallBrain;
import capabilities.GenefallBrain.*;
import com.github.stephengold.joltjni.HingeConstraint;
import java.util.*;

/** An isolated physical trial on a snapshot of actual world terrain.
 * Player physics and the evolving world are never reset by training. */
final class GenefallTrial implements AutoCloseable {
    final boolean ownsPhysics;
    final GenefallPhysics physics;byte[] genome;Body body;Policy policy;Search search;
    V spawn,restCenter;V goal;int[] ids;HingeConstraint[] joints;
    final double ground;
    boolean evolveBody=true;long morphAttempts,morphAccepted;int brainEpisodes,morphEpisodes;
    byte[] evolvedParent;
    int inheritedBones,inheritedMuscles,inheritedWeights;
    record EvolutionResult(long attempt,int bones,int muscles,double parentScore,double childScore,boolean accepted,int inherited){}
    final ArrayDeque<EvolutionResult> evolutionHistory=new ArrayDeque<>();
    long totalEpisodes;
    final ArrayDeque<Double> returns=new ArrayDeque<>();
    record Morph(byte[] genome,Body body,Policy policy,Search search){}
    Morph parent;
    capabilities.BodyIpc.Client external;
    void connectGanglion(){cancelMorph();evolveBody=false;training=false;paused=false;Arrays.fill(outputs,0);if(external==null)external=new capabilities.BodyIpc.Client(capabilities.BodyIpc.root());}
    void disconnectGanglion(){if(external!=null){external.close();external=null;Arrays.fill(outputs,0);paused=true;}}
    void externalStep(){actuate();physics.tick();liveTick();}
    float[] outputs,sensors;int ticks;double effort,progress,score;boolean training=true,paused;
    GenefallTrial(World world,byte[] bytes,double x,double z,List<Chunk> terrain){this(world,bytes,x,z,terrain,null);}
    GenefallTrial(World world,byte[] bytes,double x,double z,List<Chunk> terrain,GenefallPhysics shared){this(world,bytes,x,z,terrain,shared,null);}
    GenefallTrial(World world,byte[] bytes,double x,double z,List<Chunk> terrain,GenefallPhysics shared,List<Spec> graph){
        genome=bytes.clone();body=GenefallBrain.grow(bytes);
        int n=body.bones().size(),m=body.muscles().size();
        policy=new Policy(bytes,9+(n-1)*2+m,m,graph==null?capabilities.GenefallGraph.random(bytes,6):graph);search=new Search(bytes,policy);
        ground=world.surface(x,z);spawn=new V(x,ground,z);goal=spawn.add(new V(0,0,20));configureBody();
        ownsPhysics=shared==null;evolveBody=ownsPhysics;physics=ownsPhysics?new GenefallPhysics(spawn,false):shared;
        try{if(ownsPhysics)for(Chunk chunk:terrain)physics.terrain(chunk);reset();}
        catch(RuntimeException|Error e){if(ownsPhysics)physics.close();else physics.clearBones();throw e;}
    }
    void editBrain(List<Spec> graph,boolean preserve){editBrain(graph,preserve,null);}
    void editBrain(List<Spec> graph,boolean preserve,int[] oldIndices){
        cancelMorph();brainEpisodes=0;
        Policy next=preserve?(oldIndices==null?policy.edited(genome,graph,search.champion):policy.edited(genome,graph,search.champion,oldIndices)):new Policy(genome,policy.sensors,policy.muscles,graph);
        policy=next;search=new Search(genome,policy);training=true;paused=true;reset();
    }
    void configureBody(){
        int n=body.bones().size(),m=body.muscles().size();
        ids=new int[n];joints=new HingeConstraint[n];outputs=new float[m];sensors=new float[policy.sensors];
        double lowest=0;V rest=new V(0,0,0);for(Bone b:body.bones()){lowest=Math.min(lowest,b.center().y()-b.half().y());rest=rest.add(b.center());}
        restCenter=rest.mul(1.0/n);spawn=new V(spawn.x(),ground-lowest+1.2,spawn.z());
    }
    void restoreParent(){
        if(parent==null)return;Morph old=parent;parent=null;
        genome=old.genome;body=old.body;policy=old.policy;search=old.search;search.replay();configureBody();reset();morphEpisodes=0;
    }
    void cancelMorph(){if(parent!=null)restoreParent();}
    void setEvolveBody(boolean enabled){if(!enabled)cancelMorph();evolveBody=enabled;brainEpisodes=0;}
    Morph champion(){
        return parent==null?new Morph(genome,body,policy,search):parent;
    }
    void startMorph(){
        if(parent!=null||!Double.isFinite(search.best))return;
        byte[] child=GenefallBrain.bodyMutation(genome,++morphAttempts);if(child==null)return;
        Body nextBody=GenefallBrain.grow(child);int n=nextBody.bones().size(),m=nextBody.muscles().size();Policy next;
        try{
            var inherited=GenefallBrain.inherit(child,body,nextBody,policy,search.champion);
            next=inherited.policy();inheritedBones=inherited.matchedBones();inheritedMuscles=inherited.matchedMuscles();inheritedWeights=inherited.copiedWeights();
        }catch(IllegalArgumentException ex){return;}
        parent=new Morph(genome,body,policy,search);
        genome=child;body=nextBody;policy=next;search=new Search(child,next);morphEpisodes=0;
        try{configureBody();reset();}catch(RuntimeException ex){restoreParent();}
    }
    V direction(){V d=goal.sub(ownsPhysics?spawn:center());V h=new V(d.x(),0,d.z());return h.length()<.01?new V(0,0,1):h.unit();}
    void reset(){
        physics.clearBones();Arrays.fill(joints,null);
        for(int i=0;i<ids.length;i++){Bone b=body.bones().get(i);ids[i]=physics.bone(spawn.add(b.center()),b.half(),b.density());}
        for(Joint joint:body.joints())joints[joint.b()]=physics.hinge(ids[joint.a()],ids[joint.b()],joint.anchorA(),joint.anchorB(),joint.axis(),joint.normal(),joint.limit());
        ticks=0;effort=progress=score=0;Arrays.fill(outputs,0);Arrays.fill(sensors,0);policy.reset();
    }
    void setGoal(V p){cancelMorph();brainEpisodes=0;goal=p;search.best=Double.NEGATIVE_INFINITY;search.replay();reset();}
    V center(){V sum=new V(0,0,0);for(int id:ids)sum=sum.add(physics.pos(id));return sum.mul(1.0/ids.length);}
    static float norm(double x){return (float)Math.max(-1,Math.min(1,x));}
    void read(){
        float[] a=sensors;int i=0;V v=physics.velocity(ids[0]),up=physics.rotate(ids[0],new V(0,1,0)),d=direction(),w=physics.angular(ids[0]);
        a[i++]=norm(v.dot(d)/5);a[i++]=norm(v.y()/5);a[i++]=norm(v.dot(new V(d.z(),0,-d.x()))/5);
        a[i++]=norm(up.x());a[i++]=norm(up.y());a[i++]=norm(up.z());a[i++]=norm(w.x()/5);a[i++]=norm(w.y()/5);a[i++]=norm(w.z()/5);
        for(int j=1;j<ids.length;j++){double angle=joints[j].getCurrentAngle();a[i++]=norm(angle/1.1);a[i++]=norm(physics.angular(ids[j]).sub(physics.angular(ids[body.bones().get(j).parent()])).dot(physics.rotate(ids[body.bones().get(j).parent()],body.bones().get(j).axis()))/10);}
        for(Muscle m:body.muscles())a[i++]=norm(physics.anchor(ids[m.a()],m.anchorA()).sub(physics.anchor(ids[m.b()],m.anchorB())).length()/m.rest()-1);
    }
    void actuate(){
        if(ticks%3==0){read();if(external!=null)external.exchange(sensors,outputs);else policy.actInto(sensors,outputs);}
        for(int i=0;i<outputs.length;i++){
            Muscle m=body.muscles().get(i);int a=ids[m.a()],b=ids[m.b()];
            V aa=physics.anchor(a,m.anchorA()),bb=physics.anchor(b,m.anchorB()),delta=bb.sub(aa);double len=delta.length();
            if(len<1e-6)continue;V dir=delta.mul(1/len);
            double rate=physics.anchorVelocity(b,bb).sub(physics.anchorVelocity(a,aa)).dot(dir);
            double tension=GenefallBrain.tension(m,len,rate,outputs[i]);
            V f=dir.mul(tension);physics.force(a,aa,f);physics.force(b,bb,f.mul(-1));effort+=outputs[i]/outputs.length*GenefallPhysics.DT;
        }
    }
    boolean step(){actuate();physics.tick();ticks++;V c=center(),delta=c.sub(spawn),d=direction();
        // Initial center differs from the root; subtract its rest offset.
        delta=delta.sub(restCenter);
        progress=delta.dot(d);score=progress-.025*effort-.015*Math.abs(delta.dot(new V(d.z(),0,-d.x())));
        if(!Double.isFinite(score)||c.y()<Genefall.LOW-8||delta.length()>70){score=Double.NaN;return true;}
        return ticks>=480;
    }
    void end(){
        if(!training){paused=true;return;}
        totalEpisodes++;returns.addLast(score);if(returns.size()>96)returns.removeFirst();search.finish(score);
        if(parent!=null){
            if(++morphEpisodes>=4){
                boolean accepted=Double.isFinite(search.best)&&search.best>parent.search.best+1e-6;
                evolutionHistory.addLast(new EvolutionResult(morphAttempts,body.bones().size(),body.muscles().size(),parent.search.best,search.best,accepted,inheritedWeights));if(evolutionHistory.size()>32)evolutionHistory.removeFirst();
                if(accepted){
                    evolvedParent=parent.genome.clone();parent=null;morphAccepted++;morphEpisodes=0;brainEpisodes=0;
                    search.next();reset();
                }else{restoreParent();brainEpisodes=0;search.next();}
                return;
            }
            search.next();reset();return;
        }
        if(evolveBody&&ownsPhysics&&++brainEpisodes>=6){
            brainEpisodes=0;startMorph();if(parent!=null)return;
        }
        search.next();reset();
    }
    void replay(){if(external!=null){reset();paused=false;return;}cancelMorph();training=false;paused=false;search.replay();reset();}
    void train(){if(external!=null){paused=false;return;}if(training&&paused){paused=false;return;}cancelMorph();training=true;paused=false;search.replay();reset();}
    void faces(List<Face> out){bodyFaces(out);V g=goal;GenefallNative.gem(out,new V(g.x(),spawn.y()+.5,g.z()),.4,0xeccf69);}
    void bodyFaces(List<Face> out){
        for(int i=0;i<ids.length;i++){Bone b=body.bones().get(i);V p=physics.pos(ids[i]),axis=b.half().x()>=b.half().y()&&b.half().x()>=b.half().z()?new V(1,0,0):b.half().y()>=b.half().z()?new V(0,1,0):new V(0,0,1);
            double len=Math.max(b.half().x(),Math.max(b.half().y(),b.half().z()));V d=physics.rotate(ids[i],axis).mul(len);
            V[] corners=new V[8];for(int k=0;k<8;k++)corners[k]=p.add(physics.rotate(ids[i],new V((k&1)==0?-b.half().x():b.half().x(),(k&2)==0?-b.half().y():b.half().y(),(k&4)==0?-b.half().z():b.half().z())));
            int[][] sides={{0,2,3,1},{4,5,7,6},{0,1,5,4},{2,6,7,3},{0,4,6,2},{1,3,7,5}};for(int[] s:sides){out.add(new Face(corners[s[0]],corners[s[1]],corners[s[2]],0xd9d6bf));out.add(new Face(corners[s[0]],corners[s[2]],corners[s[3]],0xd9d6bf));}}
        for(Joint j:body.joints()){V a=physics.anchor(ids[j.a()],j.anchorA()),b=physics.anchor(ids[j.b()],j.anchorB()),p=a.add(b).mul(.5),axis=physics.rotate(ids[j.a()],j.axis());GenefallNative.gem(out,p,.13,0x73d9e8);GenefallNative.prism(out,p.sub(axis.mul(.20)),p.add(axis.mul(.20)),.055,0x498da5);}
        for(int i=0;i<outputs.length;i++){Muscle m=body.muscles().get(i);float v=outputs[i];int color=(0xc0+(int)(v*63))<<16|((int)(65+v*125))<<8|(int)(72+v*54);
            GenefallNative.prism(out,physics.anchor(ids[m.a()],m.anchorA()),physics.anchor(ids[m.b()],m.anchorB()),.035+v*.045,color);}
    }
    void liveTick(){ticks++;V c=center();progress=Math.hypot(c.x()-spawn.x(),c.z()-spawn.z());}
    public void close(){disconnectGanglion();if(ownsPhysics)physics.close();else physics.clearBones();}
}
