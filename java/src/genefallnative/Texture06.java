package genefallnative;
/** File-derived, continuous texture parameters. Distances are in lattice units.
 * No images, random state, asset lookup, or runtime file reads. */
final class Texture06 {
    record Profile(float seed,float frequency,float contrast,float grain){}
    static final Profile NONE=new Profile(0,1,0,0);
    static Profile express(String hash){
        return new Profile((float)Integer.parseInt(hash.substring(8,12),16),
            (float)(.8+7.2*Math.pow(Surface06.trait(hash,12),2)),
            (float)(.12+.34*Surface06.trait(hash,16)),
            (float)(2*Surface06.trait(hash,20)-1));
    }
    static double coordinate(double local,double anchor){return local-anchor;}
    static final String GLSL="""
        uint grainHash(ivec3 p,uint seed){
            uvec3 q=uvec3(p);
            uint h=q.x*1664525u+q.y*1013904223u+q.z*2246822519u+seed*3266489917u;
            h^=h>>16u;h*=2246822519u;h^=h>>13u;h*=3266489917u;return h^(h>>16u);
        }
        float grainValue(ivec3 p,uint seed){return float(grainHash(p,seed)&65535u)/65535.0;}
        float grainNoise(vec3 p,uint seed){
            ivec3 i=ivec3(floor(p));vec3 f=fract(p);f=f*f*(3.0-2.0*f);
            float a=mix(grainValue(i,seed),grainValue(i+ivec3(1,0,0),seed),f.x);
            float b=mix(grainValue(i+ivec3(0,1,0),seed),grainValue(i+ivec3(1,1,0),seed),f.x);
            float c=mix(grainValue(i+ivec3(0,0,1),seed),grainValue(i+ivec3(1,0,1),seed),f.x);
            float d=mix(grainValue(i+ivec3(0,1,1),seed),grainValue(i+ivec3(1,1,1),seed),f.x);
            return mix(mix(a,b,f.y),mix(c,d,f.y),f.z);
        }
        float materialGrain(vec3 p,vec4 profile){
            vec3 q=p*profile.y;
            // Evaluate the existing filter before expensive noise. Derivatives
            // must precede divergent control flow.
            float footprint=max(length(dFdx(q)),length(dFdy(q)));
            if(profile.z<=0.0||footprint>=1.15)return 0.0;
            uint seed=uint(profile.x);
            vec3 axis=normalize(vec3(grainValue(ivec3(3,5,7),seed)-.5,
                grainValue(ivec3(7,3,5),seed)-.5,grainValue(ivec3(5,7,3),seed)-.5)+vec3(.0001));
            float along=dot(q,axis);
            float grain=profile.w;
            vec3 shaped=q-axis*along*max(grain,0.0)*.91;
            float n=grainNoise(shaped,seed)-.5;
            float detail=grainNoise(shaped*2.13+vec3(19.0),seed)-.5;
            float band=sin(6.2831853*(along+1.3*n)+float(seed)*.011)*.5;
            float pattern=mix(.78*n+.22*detail,band,max(-grain,0.0));
            // Fade unresolved detail instead of flickering on distant surfaces.
            return pattern*profile.z*(1.0-smoothstep(.25,1.15,footprint));
        }
        """;
    private Texture06(){}
}
