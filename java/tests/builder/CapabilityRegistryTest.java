package builder;
import capabilities.*;
import java.nio.file.*;
public final class CapabilityRegistryTest{
    static void check(boolean b,String s){if(!b)throw new AssertionError(s);}
    public static void main(String[] args)throws Exception{
        for(var kind:BuilderProject.Kind.values())check(!CapabilityRegistry.card(kind).symbol().isBlank(),"descriptor");
        var tone=NativeSignal.fixture("tone").clip();
        check(Math.abs(CapabilityRegistry.pitch(tone)-220)<3,"pitch");
        check(Math.abs(CapabilityRegistry.rms(tone)-.35/Math.sqrt(2))<.001,"RMS");
        var project=BuilderProject.sample().add(BuilderProject.Kind.PCM_PITCH,0,0).add(BuilderProject.Kind.PCM_RMS,0,0).add(BuilderProject.Kind.KEFLEX,0,0);
        var n=project.nodes();project=project.connect("oscillator",n.get(n.size()-3).id()).connect("oscillator",n.get(n.size()-2).id()).connect("frequency",n.get(n.size()-1).id());
        var root=Files.createTempDirectory("builder-registry");
        var result=JavaBuild.compile(ProjectGenerator.spec(root,project),JavaBuild.discover(),new JavaBuild.Control());
        check(result.success(),result.diagnostics());System.out.println("CapabilityRegistryTest passed");
    }
}
