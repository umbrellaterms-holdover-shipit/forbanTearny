package genefallnative;
import java.awt.*;
import java.awt.geom.*;
import java.util.*;
import java.util.List;

/** UI-only, bounded visualization of published numerical outputs. No audio-clock work. */
final class SignalAura {
    static final int POINTS=32,MAX_PULSES=7;
    static final long LIFE=850_000_000L,EMIT_INTERVAL=100_000_000L;
    static final double REACH=145;
    static final int CELL=8;
    static final double SCREEN_RADIUS=76;
    static final Color LOW=new Color(0xd72b43),MID=new Color(0xa448e4),HIGH=new Color(0xf5e9ff);
    static final double[] COS=new double[POINTS],SIN=new double[POINTS];
    static{
        for(int i=0;i<POINTS;i++){double theta=i*2*Math.PI/POINTS;COS[i]=Math.cos(theta);SIN[i]=Math.sin(theta);}
    }
    record Profile(double rms,float[] peaks,float[] envelope){}
    record Pulse(long born,Profile profile){}
    static final class State{
        float[] previous;
        Profile profile;
        long lastSample,lastUpdate,lastPulse;
        boolean available;
        double level;
        final ArrayDeque<Pulse> pulses=new ArrayDeque<>();
        void observe(float[] values,boolean live,long now,long hold){
            boolean fresh=live&&values!=null&&values.length>0&&previous!=values;
            if(fresh){
                previous=values;profile=measure(values);lastSample=now;
                if(profile.rms()>1e-8&&(pulses.isEmpty()||now-lastPulse>=EMIT_INTERVAL)){
                    pulses.addLast(new Pulse(now,profile));lastPulse=now;
                    while(pulses.size()>MAX_PULSES)pulses.removeFirst();
                }
            }
            // A published block is a valid measurement until replaced, not a pulse
            // that becomes silence after 850 ms. Intermittent callables get a grace period.
            available=live&&profile!=null&&(values!=null||now-lastSample<=hold);
            if(!live||values==null)previous=null;
            while(!pulses.isEmpty()&&now-pulses.peekFirst().born()>=LIFE)pulses.removeFirst();
        }
        void colorize(double reference,long now){
            double dt=lastUpdate==0?.04:Math.max(0,Math.min(1,(now-lastUpdate)/1e9));lastUpdate=now;
            double target=available?exposure(profile.rms(),reference):0;
            level+=(target-level)*(1-Math.exp(-dt/(target>level?.10:.45)));
            if(level<.0001)level=0;
        }
        void update(float[] values,boolean live,long now){
            observe(values,live,now,3_000_000_000L);colorize(1,now);
        }
    }
    final Map<String,State> states=new HashMap<>();
    double reference=0;
    long lastExposure;
    static final double MIN_REFERENCE=1e-7;
    static final double RANGE_DB=36;
    double calibrate(long now,int sensitivityDb){
        double[] levels=states.values().stream().filter(s->s.available&&s.profile.rms()>0).mapToDouble(s->s.profile.rms()).sorted().toArray();
        if(levels.length>0){
            // Robust shared exposure: an extreme outlier should not wash out the whole graph.
            double target=Math.max(MIN_REFERENCE,levels[(int)Math.floor(.90*(levels.length-1))]);
            if(reference==0)reference=target;
            else{double dt=Math.max(0,Math.min(1,(now-lastExposure)/1e9));double mix=1-Math.exp(-dt/1.8);reference=Math.exp(Math.log(reference)*(1-mix)+Math.log(target)*mix);}
        }
        lastExposure=now;
        return Math.max(MIN_REFERENCE,(reference==0?1:reference)*Math.pow(10,-sensitivityDb/20.0));
    }
    static double exposure(double rms,double reference){
        if(rms<=0||!Double.isFinite(rms))return 0;
        double db=20*Math.log10(rms/Math.max(MIN_REFERENCE,reference));
        return clamp(1+db/RANGE_DB);
    }
    State state(String id){return states.computeIfAbsent(id,k->new State());}
    void retain(Set<String> ids){states.keySet().retainAll(ids);}
    void clear(){states.clear();reference=0;lastExposure=0;}
    static double clamp(double v){return Math.max(0,Math.min(1,v));}
    static double strength(double rms){return Math.pow(clamp(rms),.35);}
    static Profile measure(float[] samples){
        // At most 32 * 24 visits, irrespective of tensor size. Small tensors use all values.
        float[] peaks=new float[POINTS],envelope=new float[POINTS];double total=0;int counted=0;
        if(samples.length==0)return new Profile(0,peaks,envelope);
        for(int b=0;b<POINTS;b++){
            int start=(int)((long)b*samples.length/POINTS);
            int end=(int)((long)(b+1)*samples.length/POINTS);
            int length=Math.max(1,end-start),count=Math.min(24,length);
            double power=0;float peak=0;int valid=0;
            for(int k=0;k<count;k++){
                int pos=Math.min(samples.length-1,start+(int)(((long)k*length)/count));
                float v=samples[pos];if(!Float.isFinite(v))continue;
                double p=(double)v*v;power+=p;valid++;
                if(Math.abs(v)>Math.abs(peak))peak=v;
            }
            if(end>start){total+=power;counted+=valid;}
            peaks[b]=Math.max(-1,Math.min(1,peak));
            envelope[b]=(float)clamp(Math.sqrt(power/Math.max(1,valid)));
        }
        return new Profile(Math.sqrt(total/Math.max(1,counted)),peaks,envelope);
    }
    static Color blend(Color a,Color b,double amount){
        double v=clamp(amount);return new Color((int)Math.round(a.getRed()+(b.getRed()-a.getRed())*v),(int)Math.round(a.getGreen()+(b.getGreen()-a.getGreen())*v),(int)Math.round(a.getBlue()+(b.getBlue()-a.getBlue())*v));
    }
    static Color activityColor(double level){
        double v=clamp(level);
        return v<.40?blend(LOW,MID,v/.40):blend(MID,HIGH,(v-.40)/.60);
    }
    static Color alpha(Color color,double a){return new Color(color.getRed(),color.getGreen(),color.getBlue(),(int)Math.round(clamp(a)*255));}
    static Color body(Color base,State state){return blend(base,activityColor(state.level),.18+.50*state.level);}
    /** Signed samples deform the contour; per-sector RMS varies local crest radius. */
    static Path2D contour(double cx,double cy,double rx,double ry,Profile profile,double strength){
        Path2D p=new Path2D.Double();
        for(int i=0;i<POINTS;i++){
            double perturb=profile.peaks()[i]*9*strength+profile.envelope()[i]*5*strength;
            // Rounded-square core gradually becomes an ellipse as the radius grows.
            double x=cx+COS[i]*(rx+perturb),y=cy+SIN[i]*(ry+perturb);
            if(i==0)p.moveTo(x,y);else p.lineTo(x,y);
        }
        p.closePath();return p;
    }
    record Emitter(State state,double x,double y,double radius){}
    // Draw one interpolated field, not separate translucent circles. Each cell blends all
    // nearby sources by distance; the travelling wavefronts raise/lower the local energy.
    static final class Heatmap {
        java.awt.image.BufferedImage image;
        float[] weight,energy,crests,hot;
        final int[] palette=new int[256];
        Heatmap(){
            for(int i=0;i<256;i++)palette[i]=activityColor(i/255.0).getRGB()&0xffffff;
        }
        void ensure(int w,int h){
            if(image!=null&&image.getWidth()==w&&image.getHeight()==h)return;
            image=new java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_ARGB);
            weight=new float[w*h];energy=new float[w*h];crests=new float[w*h];hot=new float[w*h];
        }
        java.awt.image.BufferedImage render(List<Emitter> sources,int width,int height,long now){
            int w=Math.max(1,(width+CELL-1)/CELL),h=Math.max(1,(height+CELL-1)/CELL);
            ensure(w,h);Arrays.fill(weight,0);Arrays.fill(energy,0);Arrays.fill(crests,0);Arrays.fill(hot,0);
            for(Emitter source:sources){
                State state=source.state();double cx=source.x()/CELL,cy=source.y()/CELL,r=source.radius()/CELL;
                if(r<=0)continue;
                int x0=Math.max(0,(int)Math.floor(cx-r)),x1=Math.min(w-1,(int)Math.ceil(cx+r));
                int y0=Math.max(0,(int)Math.floor(cy-r)),y1=Math.min(h-1,(int)Math.ceil(cy+r));
                Pulse[] pulses=state.pulses.toArray(Pulse[]::new);
                double[] fronts=new double[pulses.length],amplitudes=new double[pulses.length];
                for(int p=0;p<pulses.length;p++){
                    double age=clamp((now-pulses[p].born())/(double)LIFE);
                    fronts[p]=.12+.83*age;amplitudes[p]=state.level*(1-age);
                }
                for(int y=y0;y<=y1;y++)for(int x=x0;x<=x1;x++){
                    double dx=(x+.5-cx)/r,dy=(y+.5-cy)/r,d2=dx*dx+dy*dy;
                    if(d2>=1)continue;
                    double d=Math.sqrt(d2),fall=1-d2;fall*=fall;
                    // Missing/failed nodes have little influence on the visible heat field.
                    if(state.profile==null)fall*=.12;
                    else if(!state.available)fall*=.25+.75*state.level;
                    double ripple=0;
                    if(pulses.length>0){
                        int sector=(int)Math.floor((Math.atan2(dy,dx)+Math.PI)*POINTS/(2*Math.PI))%POINTS;
                        for(int p=0;p<pulses.length;p++){
                            Profile profile=pulses[p].profile();
                            double front=fronts[p]+.035*profile.peaks()[sector];
                            double delta=Math.abs(d-front);
                            // Broad, soft crests driven by the actual sampled waveform envelope.
                            if(delta<.16){
                                double ridge=1-delta/.16;
                                ripple+=ridge*ridge*amplitudes[p]*(.35+.65*profile.envelope()[sector]);
                            }
                        }
                    }
                    int i=y*w+x;
                    weight[i]+=(float)fall;
                    double weighted=fall*(.22+.78*state.level);
                    energy[i]+=(float)(weighted*state.level);
                    hot[i]=Math.max(hot[i],(float)(state.level*Math.sqrt(fall)));
                    crests[i]+=(float)(fall*ripple);
                }
            }
            int[] pixels=((java.awt.image.DataBufferInt)image.getRaster().getDataBuffer()).getData();
            for(int i=0;i<pixels.length;i++){
                double sum=weight[i];
                if(sum<.0001){pixels[i]=0;continue;}
                // Quiet activity remains red; overlapping fields mix continuously instead
                // of letting the last painted node hide the previous ones.
                double level=clamp(Math.max(energy[i]/sum,.92*hot[i])+.58*crests[i]/Math.max(1,sum));
                double coverage=1-Math.exp(-2.2*sum);
                int alpha=(int)Math.round(255*coverage*(.38+.62*level));
                pixels[i]=(alpha<<24)|palette[(int)Math.round(level*255)];
            }
            return image;
        }
        void paint(Graphics2D g,List<Emitter> sources,int width,int height,long now){
            if(width<=0||height<=0)return;
            var raster=render(sources,width,height,now);
            Graphics2D copy=(Graphics2D)g.create();
            copy.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            copy.drawImage(raster,0,0,width,height,null);copy.dispose();
        }
    }
    // Compatibility helper used by the renderer's isolated tests.
    static void paint(Graphics2D g,State state,double x,double y,double w,double h,double zoom,long now){
        double cx=x+w/2,cy=y+h/2,r=Math.max(SCREEN_RADIUS,Math.hypot(w,h)*.75);
        int size=(int)Math.ceil(r*2+2);
        Graphics2D copy=(Graphics2D)g.create();copy.translate(cx-r,cy-r);
        new Heatmap().paint(copy,List.of(new Emitter(state,r,r,r)),size,size,now);copy.dispose();
    }
}
