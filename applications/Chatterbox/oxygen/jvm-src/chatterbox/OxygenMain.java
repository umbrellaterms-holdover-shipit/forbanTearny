package chatterbox;

import java.nio.file.*;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import static chatterbox.Json.*;
import java.util.concurrent.CountDownLatch;

/** Executable headless process with optional local HTTP capability. */
public final class OxygenMain {
    public static void main(String[] args){
        Path config=Path.of("oxygen.json");boolean check=false;int port=-1;Path control=null,relocate=null;String seed=null;
        for(int i=0;i<args.length;i++){
            switch(args[i]){
                case "--check" -> check=true;
                case "--config" -> {if(++i==args.length){usage();System.exit(2);return;}config=Path.of(args[i]);}
                case "--http" -> {if(++i==args.length){usage();System.exit(2);return;}try{port=Integer.parseInt(args[i]);if(port<0||port>65535)throw new NumberFormatException();}catch(NumberFormatException ex){usage();System.exit(2);return;}}
                case "--control-dir" -> {if(++i==args.length){usage();System.exit(2);return;}control=Path.of(args[i]);}
                case "--relocate-from" -> {if(++i==args.length){usage();System.exit(2);return;}relocate=Path.of(args[i]);}
                case "--seed-vault-id" -> {if(++i==args.length){usage();System.exit(2);return;}seed=args[i];}
                case "--help" -> {usage();return;}
                default -> {usage();System.exit(2);return;}
            }
        }
        try{
            var settings=OxygenConfig.load(config);
            if(relocate!=null||seed!=null){
                if(check||port>=0||control!=null||relocate!=null&&seed!=null)throw new IOException("Identity maintenance must be used alone");
                if(!Files.isDirectory(settings.vault()))throw new IOException("Identity maintenance requires an existing vault directory");
                var vault=new Vault(settings.vault());
                try(var lease=VaultLease.acquire(vault)){
                    if(relocate!=null)System.out.println("Relocated: "+stringify(ReplicaIdentity.relocate(vault,settings.profile(),relocate).json()));
                    else{ReplicaIdentity.seed(vault,seed);System.out.println("Logical seed recorded; common base unverified; sync disabled");}
                }
                return;
            }
            if(control!=null){
                if(check||port<0)throw new IOException("Control directory requires HTTP mode");
                if(Files.isSymbolicLink(control))throw new IOException("Linked control directory excluded");
                control=control.toRealPath();
                if(Files.getFileStore(control).supportsFileAttributeView("posix")&&Files.getPosixFilePermissions(control).stream().anyMatch(x->x.name().startsWith("GROUP_")||x.name().startsWith("OTHERS_")))throw new IOException("Control directory requires owner-only permissions");
                if(control.startsWith(settings.vault())||Files.exists(control.resolve("ready.json"),LinkOption.NOFOLLOW_LINKS))
                    throw new IOException("Control directory must be unused and outside the vault");
            }
            var runtime=JvmOxygenHost.open(settings);
            OxygenHttp started=null;
            try{if(port>=0&&!check)started=new OxygenHttp(runtime,port,ApiCredential.loadOrCreate(settings.profile()));}
            catch(Exception ex){runtime.close();throw ex;}
            final OxygenHttp http=started;
            Thread hook=new Thread(()->{try{if(http!=null)http.close();runtime.close();}catch(RuntimeException ex){
                System.err.println("Oxygen shutdown incomplete: "+ex.getMessage());
            }},"oxygen-shutdown");
            Runtime.getRuntime().addShutdownHook(hook);
            try{
                System.out.println("Oxygen ready: "+Json.stringify(runtime.status()));
                if(http!=null)System.out.println("Oxygen HTTP: http://127.0.0.1:"+http.port()+"/v1/status");
                if(control!=null){
                    long pid=ProcessHandle.current().pid();
                    write(control.resolve("ready.json"),obj("version",1,"pid",pid,"port",http.port(),"instance",http.instance(),"config",config.toRealPath().toString(),"started",ProcessHandle.current().info().startInstant().map(Object::toString).orElse("")));
                    Path stop=control.resolve("stop.request");
                    while(true){
                        if(Files.isRegularFile(stop,LinkOption.NOFOLLOW_LINKS)&&Files.size(stop)<=64&&Files.readString(stop).strip().equals(Long.toString(pid)))break;
                        TimeUnit.MILLISECONDS.sleep(500);
                    }
                }else if(!check)new CountDownLatch(1).await();
            }finally{
                if(http!=null)http.close();runtime.close();
                Runtime.getRuntime().removeShutdownHook(hook);
            }
        }catch(InterruptedException ex){Thread.currentThread().interrupt();}
        catch(Exception ex){System.err.println("Oxygen startup/shutdown failed: "+ex.getMessage());System.exit(1);}
    }
    private static void usage(){System.out.println("java -jar build/Oxygen.jar [--config oxygen.json] [--check] [--http PORT] [--control-dir DIRECTORY] | --relocate-from OLD_PATH | --seed-vault-id UUID");}
}
