package maritime;

import java.nio.file.*;

public final class NativeWorldPathsTest {
    static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args)throws Exception{
        Path base=Files.createTempDirectory("maritime-paths");
        String[] keys={"maritime.data","maritime.root","maritime.excludeRoot"};
        String[] old=java.util.Arrays.stream(keys).map(System::getProperty).toArray(String[]::new);
        try{
            for(String name:new String[]{"first","second"}){
                Path data=base.resolve(name),root=base.resolve(name+"-source");
                System.setProperty(keys[0],data.toString());
                System.setProperty(keys[1],root.toString());
                System.setProperty(keys[2],base.toString());
                Build03.resetPaths();
                check(Build03.DATA.equals(data)&&Build03.ROOT.equals(root));
                check(Build03.CURRENT.equals(data.resolve("current"))&&Build03.EXCLUDED.equals(base));
                check(Audio04.file().equals(data.resolve("audio.properties")));
                check(Controls04.file().equals(data.resolve("controls.properties")));
                check(RegionGrid.settings().equals(data.resolve("settings.properties")));
                check(Build03.catalog==null&&Build03.playable==null);
                Build03.catalog=java.util.List.of();Build03.playable=java.util.List.of();
            }
            System.out.println("NativeWorldPathsTest passed");
        }finally{
            for(int i=0;i<keys.length;i++){if(old[i]==null)System.clearProperty(keys[i]);else System.setProperty(keys[i],old[i]);}
            Build03.resetPaths();Files.deleteIfExists(base);
        }
    }
}
