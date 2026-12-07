package chatterbox;

import java.util.*;

/** Eleven independent local walkers. Coordinates and reading ranges are document-relative. */
final class AntColony {
    static final int COUNT=11, MAX_COUNT=1111, HISTORY=8, TRAIL=28;
    record Visit(String note,double start,double end,String action,String target){}
    record Sample(int ant,long serial,List<Visit> visits,List<String> encountered,String assignment,String genome){Sample(int ant,long serial,List<Visit> visits,List<String> encountered,String assignment){this(ant,serial,visits,encountered,assignment,"");}Sample(int ant,long serial,List<Visit> visits,List<String> encountered){this(ant,serial,visits,encountered,"","");}}
    record Route(String target,DocumentGraph.Edge edge,boolean reverse,double exit,String action){}
    record Marker(int ant,String note,String target,DocumentGraph.Point point,List<DocumentGraph.Point> trail,String action,double angle){}
    record Range(int start,int end){}
    /** java.util.Random's 48-bit algorithm, with explicit serializable state. */
    static final class WalkRandom extends Random {
        private static final long MASK=(1L<<48)-1,MULT=0x5DEECE66DL;
        private long state;
        WalkRandom(long seed){super(0);setSeed(seed);}
        @Override public synchronized void setSeed(long seed){state=(seed^MULT)&MASK;}
        @Override protected synchronized int next(int bits){state=(state*MULT+11)&MASK;return (int)(state>>>(48-bits));}
        synchronized long checkpoint(){return state;}
        synchronized void restore(long value){if(value<0||value>MASK)throw new IllegalArgumentException("Invalid random state");state=value;}
    }
    static final class Ant {
        final int id; final WalkRandom random; final ArrayDeque<Visit> history=new ArrayDeque<>();
        final ArrayDeque<DocumentGraph.Point> trail=new ArrayDeque<>();
        AgentGenomes.Genome genome;
        String note; double fraction,entryX,progress,trailTime; boolean traveling; Route route;
        long visits,submitted,encounters; double encounterCooldown; String visualAction="";long visualUntil,crossingUntil; final ArrayDeque<String> observed=new ArrayDeque<>();
        Ant(int id,long seed,String note,double fraction){this.id=id;random=new WalkRandom(seed);this.note=note;this.fraction=fraction;entryX=.5;}
    }
    static final class Geometry {
        final DocumentGraph.Layout layout;
        final Map<String,DocumentGraph.Box> boxes=new LinkedHashMap<>();
        final Map<DocumentGraph.Edge,DocumentGraph.Wire> wires=new HashMap<>();
        final Map<String,List<DocumentGraph.Wire>> incident=new HashMap<>();
        final Map<String,Integer> degrees=new HashMap<>();
        int degree(String id){return degrees.computeIfAbsent(id,k->(int)incident.getOrDefault(k,List.of()).stream().map(w->w.edge().from().equals(k)?w.edge().to():w.edge().from()).filter(x->!x.equals(k)).distinct().count());}
        Geometry(DocumentGraph.Layout layout){this.layout=layout;for(var b:layout.boxes())boxes.put(b.doc().path(),b);for(var w:layout.wires()){wires.put(w.edge(),w);incident.computeIfAbsent(w.edge().from(),k->new ArrayList<>()).add(w);if(!w.edge().from().equals(w.edge().to()))incident.computeIfAbsent(w.edge().to(),k->new ArrayList<>()).add(w);}}
    }
    final List<Ant> ants=new ArrayList<>(); final WalkRandom random; Geometry geometry; int nextSample, count=COUNT;long decisions;
    AntColony(long seed){random=new WalkRandom(seed);}
    ColonyAttention attention;
    List<AgentGenomes.Genome> startingGenomes=List.of();
    void assignMissingGenomes(List<AgentGenomes.Genome> enabled){startingGenomes=List.copyOf(enabled);for(Ant a:ants)assign(a);}
    private void assign(Ant a){if(a.genome==null&&!startingGenomes.isEmpty())a.genome=startingGenomes.get((a.id-1)%startingGenomes.size());}
    private Ant newAnt(int id,long seed,String note,double fraction){var a=new Ant(id,seed,note,fraction);assign(a);return a;}
    double routeWeight(Ant a,String path){return attentionWeight(path)*(a.genome==null?1:a.genome.weight(path));}
    private String genomeId(Ant a){return a.genome==null?"":a.genome.id();}
    double attentionWeight(String path){return attention==null?1:attention.weight(path);}
    void reset(DocumentGraph.Layout layout){geometry=new Geometry(layout);ants.clear();nextSample=0;decisions=0;var ids=new ArrayList<>(geometry.boxes.keySet());if(ids.isEmpty())return;Collections.shuffle(ids,random);for(int i=0;i<count;i++)ants.add(newAnt(i+1,random.nextLong(),ids.get(i%ids.size()),0));}
    static int parseCount(String text){String value=text.strip();if(!value.matches("[0-9]+|[0-9]{1,3}(,[0-9]{3})+"))throw new IllegalArgumentException("Enter a whole number of ants.");int n=Integer.parseInt(value.replace(",",""));if(n<1||n>MAX_COUNT)throw new IllegalArgumentException("Ant count must be between 1 and 1,111.");return n;}
    void resize(int desired){if(desired<1||desired>MAX_COUNT)throw new IllegalArgumentException("Invalid ant count");count=desired;while(ants.size()>count)ants.remove(ants.size()-1);if(geometry!=null&&!geometry.boxes.isEmpty()){var ids=new ArrayList<>(geometry.boxes.keySet());while(ants.size()<count)ants.add(newAnt(ants.size()+1,random.nextLong(),ids.get(random.nextInt(ids.size())),0));}nextSample=ants.isEmpty()?0:nextSample%ants.size();}
    void updateGeometry(DocumentGraph.Layout layout){if(geometry!=null&&geometry.layout==layout)return;var previous=geometry;geometry=new Geometry(layout);if(geometry.boxes.isEmpty()){ants.clear();return;}for(Ant ant:ants){if(previous!=null)ant.history.removeIf(v->{var old=previous.boxes.get(v.note());var next=geometry.boxes.get(v.note());return old==null||next==null||old.doc().length()!=next.doc().length();});if(!geometry.boxes.containsKey(ant.note)){ant.note=geometry.boxes.keySet().iterator().next();ant.fraction=0;ant.entryX=.5;ant.route=null;ant.progress=0;ant.traveling=false;}if(ant.route!=null&&(!geometry.boxes.containsKey(ant.route.target())||ant.route.edge()!=null&&!geometry.wires.containsKey(ant.route.edge()))){ant.route=null;ant.progress=0;ant.traveling=false;}}}
    static double arrival(Route r,DocumentGraph.Wire w){return r.reverse()?w.edge().offset():w.top()?0:1;}
    static double exit(Route r,DocumentGraph.Wire w){return r.reverse()?(w.top()?0:1):w.edge().offset();}
    static double clamp(double f){return Math.max(0,Math.min(1,f));}
    static Range range(int length,double a,double b,int limit){int lo=(int)Math.floor(clamp(Math.min(a,b))*length),hi=(int)Math.ceil(clamp(Math.max(a,b))*length);if(hi-lo>limit){lo+=(hi-lo-limit)/2;hi=lo+limit;}return new Range(lo,hi);}
    Route choose(Ant a){var options=new ArrayList<Route>();for(var w:geometry.incident.getOrDefault(a.note,List.of())){var e=w.edge();if(e.from().equals(a.note)&&!e.to().equals(a.note))options.add(new Route(e.to(),e,false,e.offset(),"walk"));if(e.to().equals(a.note)&&!e.from().equals(a.note))options.add(new Route(e.from(),e,true,w.top()?0:1,"backlink"));}
        double roll=a.random.nextDouble();if(roll<.68&&!options.isEmpty()){
            // Favor close exits and less recently encountered destinations, without prohibiting revisits.
            double total=0;double[] weights=new double[options.size()];for(int i=0;i<options.size();i++){var r=options.get(i);long recent=a.history.stream().filter(v->v.note().equals(r.target())).count();weights[i]=routeWeight(a,r.target())/((.25+Math.abs(r.exit()-a.fraction))*(1+recent*2));total+=weights[i];}double pick=a.random.nextDouble()*total;for(int i=0;i<options.size();i++){pick-=weights[i];if(pick<=0)return options.get(i);}return options.get(options.size()-1);
        }
        // A peripheral walker sometimes heads toward the nearest connected area rather than endlessly circling the beard.
        if(options.size()<=2&&a.random.nextDouble()<.35){var here=geometry.boxes.get(a.note);var dest=geometry.boxes.values().stream().filter(b->!b.doc().path().equals(a.note)&&geometry.incident.getOrDefault(b.doc().path(),List.of()).size()>=3).min(Comparator.comparingDouble(b->Math.hypot(b.cx()-here.cx(),b.cy()-here.cy())/routeWeight(a,b.doc().path()))).orElse(null);if(dest!=null)return new Route(dest.doc().path(),null,false,dest.cy()<here.cy()?0:1,"forage");}
        if(roll<.88||options.isEmpty()){
            var here=geometry.boxes.get(a.note);var near=geometry.boxes.values().stream().filter(b->!b.doc().path().equals(a.note)).sorted(Comparator.comparingDouble(b->Math.hypot(b.cx()-here.cx(),b.cy()-here.cy()))).limit(5).toList();if(!near.isEmpty()){double[] weights=new double[near.size()];for(int i=0;i<near.size();i++)weights[i]=routeWeight(a,near.get(i).doc().path());var dest=attention==null&&a.genome==null?near.get(a.random.nextInt(near.size())):near.get(ColonyAttention.pick(a.random,weights));return new Route(dest.doc().path(),null,false,dest.cy()<here.cy()?0:1,"nearby");}
        }
        // Read across the document before making another choice.
        return new Route(a.note,null,false,a.fraction<.5?1:0,"read");
    }
    DocumentGraph.Point notePoint(Ant a){var b=geometry.boxes.get(a.note);return new DocumentGraph.Point(b.x()+a.entryX*b.width(),b.y()+a.fraction*b.height());}
    DocumentGraph.Point exitPoint(Ant a){var b=geometry.boxes.get(a.note);var r=a.route;if(r.edge()!=null){var w=geometry.wires.get(r.edge());if(w!=null)return r.reverse()?new DocumentGraph.Point(w.tx(),w.ty()):new DocumentGraph.Point(w.sx(),w.sy());}return new DocumentGraph.Point(b.cx(),b.y()+r.exit()*b.height());}
    DocumentGraph.Point destination(Ant a){var r=a.route;var b=geometry.boxes.get(r.target());if(r.edge()!=null){var w=geometry.wires.get(r.edge());if(w!=null)return r.reverse()?new DocumentGraph.Point(w.sx(),w.sy()):new DocumentGraph.Point(w.tx(),w.ty());}return new DocumentGraph.Point(b.cx(),b.y());}
    static DocumentGraph.Point lerp(DocumentGraph.Point a,DocumentGraph.Point b,double f){return new DocumentGraph.Point(a.x()+(b.x()-a.x())*f,a.y()+(b.y()-a.y())*f);}
    static double distance(DocumentGraph.Point a,DocumentGraph.Point b){return Math.hypot(a.x()-b.x(),a.y()-b.y());}
    static DocumentGraph.Point curve(DocumentGraph.Wire w,double t,boolean simple){var a=new DocumentGraph.Point(w.sx(),w.sy());var b=new DocumentGraph.Point(w.tx(),w.ty());if(simple)return lerp(a,b,t);double bend=Math.max(38,Math.min(170,Math.abs(w.tx()-w.sx())*.36+28)),dx=w.right()?bend:-bend,dy=w.top()?-bend:bend,u=1-t;return new DocumentGraph.Point(u*u*u*w.sx()+3*u*u*t*(w.sx()+dx)+3*u*t*t*w.tx()+t*t*t*w.tx(),u*u*u*w.sy()+3*u*u*t*w.sy()+3*u*t*t*(w.ty()+dy)+t*t*t*w.ty());}
    DocumentGraph.Point point(Ant a,boolean simple){if(a.route==null)return notePoint(a);if(!a.traveling)return lerp(notePoint(a),exitPoint(a),a.progress);var w=geometry.wires.get(a.route.edge());return w==null?lerp(exitPoint(a),destination(a),a.progress):curve(w,a.route.reverse()?1-a.progress:a.progress,simple);}
    void record(Ant a,double end){if(attention!=null&&Math.abs(end-a.fraction)>.001)attention.visit(a.note);a.history.addLast(new Visit(a.note,a.fraction,end,a.route.action(),a.route.target()));while(a.history.size()>HISTORY)a.history.removeFirst();a.visits++;}
    void arrive(Ant a){var r=a.route;var dest=geometry.boxes.get(r.target());var p=destination(a);var w=geometry.wires.get(r.edge());a.note=r.target();a.fraction=w==null?0:arrival(r,w);a.entryX=clamp((p.x()-dest.x())/dest.width());a.progress=0;a.route=null;a.traveling=false;}
    void observe(Ant a,String id){a.observed.remove(id);a.observed.addLast(id);while(a.observed.size()>12)a.observed.removeFirst();}
    boolean encounter(Ant a,DocumentGraph.Point before,DocumentGraph.Point after,boolean simple){
        a.encounterCooldown=Math.max(0,a.encounterCooldown-distance(before,after));boolean mayTransfer=a.encounterCooldown<=0;
        for(var h:AntTerrain.encounters(geometry,before,after,a.route,a.note,simple)){
            a.encounters++;a.crossingUntil=System.nanoTime()+600_000_000L;observe(a,a.note);observe(a,a.route.target());
            if(h.wire()==null){observe(a,h.note());if(!mayTransfer||attention!=null&&a.random.nextDouble()>=attentionWeight(h.note()))continue;var dest=geometry.boxes.get(h.note());a.note=h.note();a.fraction=h.fraction();a.entryX=clamp((h.point().x()-dest.x())/dest.width());a.progress=0;a.traveling=false;a.route=choose(a);a.encounterCooldown=45;return true;}
            var w=h.wire();observe(a,w.edge().from());observe(a,w.edge().to());
            // Both crossed threads are observed even when the ant elects to continue.
            if(mayTransfer&&a.random.nextDouble()<.5){boolean reverse=attention==null?a.random.nextBoolean():a.random.nextDouble()<attentionWeight(w.edge().from())/(attentionWeight(w.edge().from())+attentionWeight(w.edge().to()));a.note=reverse?w.edge().to():w.edge().from();a.route=new Route(reverse?w.edge().from():w.edge().to(),w.edge(),reverse,reverse?(w.top()?0:1):w.edge().offset(),reverse?"backlink":"walk");a.fraction=exit(a.route,w);a.progress=reverse?1-h.fraction():h.fraction();a.traveling=true;a.encounterCooldown=45;return true;}
        }return false;
    }
    void tick(DocumentGraph.Layout layout,double seconds,double speed){tick(layout,seconds,speed,true);}
    void tick(DocumentGraph.Layout layout,double seconds,double speed,boolean simple){updateGeometry(layout);if(geometry.boxes.isEmpty()){ants.clear();return;}if(ants.isEmpty())reset(layout);double travel=Math.max(0,Math.min(.2,seconds))*Math.max(0,speed);for(Ant a:ants){if(!geometry.boxes.containsKey(a.note)){a.note=geometry.boxes.keySet().iterator().next();a.fraction=0;a.entryX=.5;a.route=null;a.progress=0;a.traveling=false;}if(a.route!=null&&(!geometry.boxes.containsKey(a.route.target())||a.route.edge()!=null&&!geometry.wires.containsKey(a.route.edge()))){a.route=null;a.progress=0;a.traveling=false;}if(a.route==null){a.route=choose(a);a.progress=0;}
            // Bound transitions per pulse, even if a link joins touching or overlapping rectangles.
            double left=travel;for(int transition=0;transition<4&&left>0;transition++){var r=a.route;var w=geometry.wires.get(r.edge());double end=w==null?r.exit():exit(r,w);double length=a.traveling?Math.max(30,distance(exitPoint(a),destination(a))):Math.max(20,distance(notePoint(a),exitPoint(a)));var before=a.traveling?point(a,simple):null;double advance=Math.min(1-a.progress,left/length);a.progress+=advance;left-=advance*length;if(before!=null&&encounter(a,before,point(a,simple),simple))break;if(a.progress<1-1e-9)break;if(!a.traveling){record(a,end);if(r.action().equals("read")){a.fraction=end;a.entryX=.5;a.route=choose(a);a.progress=0;}else{a.traveling=true;a.progress=0;}}else{arrive(a);a.route=choose(a);}}
            a.trailTime+=seconds;if(a.trailTime>=.18){a.trailTime=0;a.trail.addLast(point(a,true));while(a.trail.size()>TRAIL)a.trail.removeFirst();}
        }}
    void mark(int id,String action){for(var ant:ants)if(ant.id==id){ant.visualAction=action;ant.visualUntil=action.equals("evaluating")?Long.MAX_VALUE:System.nanoTime()+3_000_000_000L;break;}}
    String state(Ant a,long now){if(now<a.visualUntil&&!a.visualAction.isBlank())return a.visualAction;if(now<a.crossingUntil)return "crossing";return a.route==null||!a.traveling?"reading":a.route.action();}
    double angle(Ant a,boolean simple){if(a.route==null)return Math.PI/2;DocumentGraph.Point p,q;if(!a.traveling){p=notePoint(a);q=exitPoint(a);}else{var wire=geometry.wires.get(a.route.edge());if(wire==null){p=exitPoint(a);q=destination(a);}else{double u=Math.max(0,a.progress-.002),v=Math.min(1,a.progress+.002);p=curve(wire,a.route.reverse()?1-u:u,simple);q=curve(wire,a.route.reverse()?1-v:v,simple);}}double dx=q.x()-p.x(),dy=q.y()-p.y();return Math.hypot(dx,dy)<1e-9?Math.PI/2:Math.atan2(dy,dx);}
    List<Marker> markers(boolean simple){if(geometry==null)return List.of();var out=new ArrayList<Marker>();long now=System.nanoTime();for(Ant a:ants)out.add(new Marker(a.id,a.note,a.route==null?a.note:a.route.target(),point(a,simple),List.copyOf(a.trail),state(a,now),angle(a,simple)));return out;}
    Sample ready(){
        boolean wantForage=decisions%4==2,wantExtract=decisions%4==3;Sample best=null,fallback=null,extract=null;int bestScore=Integer.MIN_VALUE;double extractScore=0;
        for(int i=0;i<ants.size();i++){Ant a=ants.get((nextSample+i)%ants.size());if(a.visits-a.submitted<4)continue;var visits=a.history.stream().filter(v->geometry.boxes.containsKey(v.note())).toList();
            if(wantExtract){for(var visit:visits){var doc=geometry.boxes.get(visit.note()).doc();double span=Math.abs(visit.end()-visit.start())*doc.length();if(AntExtract.eligible(visit.note(),doc.length(),visit.start(),visit.end())&&span>extractScore){extractScore=span;extract=new Sample(a.id,a.visits,visits,List.copyOf(a.observed),"extract",genomeId(a));}}}
            if(visits.stream().map(Visit::note).distinct().count()<2||visits.stream().noneMatch(v->Math.abs(v.end()-v.start())>.01))continue;
            var seen=new LinkedHashSet<String>();for(var visit:visits){seen.add(visit.note());seen.add(visit.target());}seen.addAll(a.observed);seen.retainAll(geometry.boxes.keySet());int highest=0,lowest=Integer.MAX_VALUE;for(String id:seen){int d=geometry.degree(id);highest=Math.max(highest,d);lowest=Math.min(lowest,d);}
            boolean canNest=highest>=2,canForage=lowest<=2;
            if(Math.floorMod(a.visits+a.id,5)==0&&seen.stream().filter(GuidebookAbsorption::nestPath).limit(2).count()==2)return new Sample(a.id,a.visits,visits,List.copyOf(a.observed),"guidebook",genomeId(a));
            String assignment=wantForage&&canForage?"forage":canNest?"differentiate":canForage?"forage":"local";var candidate=new Sample(a.id,a.visits,visits,List.copyOf(a.observed),assignment,genomeId(a));if(fallback==null)fallback=candidate;
            if(wantForage?canForage:canNest){int score=wantForage?2-lowest:highest;if(score>bestScore){best=candidate;bestScore=score;}}
        }return extract!=null?extract:best!=null?best:fallback;
    }
    void submitted(Sample sample){for(int i=0;i<ants.size();i++){Ant a=ants.get(i);if(a.id==sample.ant()){a.submitted=Math.max(a.submitted,sample.serial());nextSample=(i+1)%ants.size();decisions++;}}}
}
