package builder;
import java.nio.file.*;
import java.util.*;
public class B01Checks {
    static void require(boolean b){if(!b)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        String suffix=System.getProperty("os.name","").toLowerCase(Locale.ROOT).startsWith("windows")?".exe":"";
        Path root=Files.createTempDirectory("builder-check"),java=Path.of(System.getProperty("java.home"),"bin","java"+suffix),javac=java.resolveSibling("javac"+suffix),dep=Files.createDirectory(root.resolve("dep"));
        Path f=dep.resolve("x.class");Files.writeString(f,"first");var sources=Map.of("App.java","class App {}");
        String a=BuildFingerprint.compute(sources,List.of(dep),"App",javac,java,()->false);
        require(a.equals(BuildFingerprint.compute(sources,List.of(dep),"App",javac,java,()->false)));
        var modified=Files.getLastModifiedTime(f);Files.writeString(f,"other");Files.setLastModifiedTime(f,modified);
        require(!a.equals(BuildFingerprint.compute(sources,List.of(dep),"App",javac,java,()->false)));
        require(!a.equals(BuildFingerprint.compute(Map.of("App.java","class App {int a;}"),List.of(dep),"App",javac,java,()->false)));
        try {BuildFingerprint.compute(sources,List.of(dep),"App",javac,java,()->true);throw new AssertionError();}catch(InterruptedException expected){}
        Path bad=root.resolve("Bad.java");Files.writeString(bad,"class Bad { int x = ; }");
        Process p=new ProcessBuilder(javac.toString(),"-XDrawDiagnostics",bad.toString()).redirectErrorStream(true).start();String log=new String(p.getInputStream().readAllBytes());require(p.waitFor()!=0);var d=CompilerDiagnostics.parse(log);require(d.size()==1&&d.get(0).line()==1&&d.get(0).column()>0&&d.get(0).file().endsWith("Bad.java"));
        require(CompilerDiagnostics.parse("C:\\tmp\\Bad.java:9:7: compiler.err.expected: token").get(0).column()==7);
        System.out.println("B01Checks passed: fingerprint, changed bytes with same mtime, cancellation, real javac diagnostic, Windows-style path");
    }
}
