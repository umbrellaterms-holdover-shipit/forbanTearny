package chatterbox;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/** A conservative optional Windows network-cost signal; the user must also opt in. */
final class NetworkCost {
    private static long checked;
    private static boolean metered;
    static synchronized boolean metered(){
        long now=System.nanoTime();if(checked!=0&&now-checked<30_000_000_000L)return metered;
        checked=now;
        if(!System.getProperty("os.name","").toLowerCase(Locale.ROOT).contains("windows"))return false;
        Process process=null;
        try{
            String command="$ErrorActionPreference='Stop';$p=[Windows.Networking.Connectivity.NetworkInformation,Windows.Networking.Connectivity,ContentType=WindowsRuntime]::GetInternetConnectionProfile();if($null -eq $p){'unknown'}else{$c=$p.GetConnectionCost();if($c.Roaming -or $c.OverDataLimit -or $c.ApproachingDataLimit -or ($c.NetworkCostType -eq 'Fixed') -or ($c.NetworkCostType -eq 'Variable')){'metered'}else{$c.NetworkCostType.ToString()}}";
            process=new ProcessBuilder("powershell.exe","-NoLogo","-NoProfile","-NonInteractive","-Command",command).redirectErrorStream(true).start();
            if(!process.waitFor(4,TimeUnit.SECONDS)){process.destroyForcibly();return metered;}
            String result=new String(process.getInputStream().readNBytes(4096),StandardCharsets.UTF_8).strip();
            if(process.exitValue()==0){if(result.equalsIgnoreCase("metered"))metered=true;else if(result.equalsIgnoreCase("Unrestricted"))metered=false;}
        }catch(InterruptedException ex){Thread.currentThread().interrupt();}
        catch(Exception ignored){}
        finally{if(process!=null&&process.isAlive())process.destroyForcibly();}
        return metered;
    }
}
