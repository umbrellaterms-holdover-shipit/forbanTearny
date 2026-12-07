package chatterbox;

import java.io.*;
import java.net.URI;
import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.TimeUnit;
import static chatterbox.Json.*;

/** Explicit child-process launcher. Closing a client never stops Oxygen. */
final class LocalOxygen {
    record Session(Path directory,Path credential,long pid,int port,String instance,String started){
        boolean running(){return ProcessHandle.of(pid).filter(ProcessHandle::isAlive).filter(p->started.isBlank()||p.info().startInstant().map(Object::toString).orElse("").equals(started)).isPresent();}
        OxygenClient connect()throws IOException,InterruptedException{
            if(!running())throw new IOException("Local Oxygen process is no longer running");
            if(Files.isSymbolicLink(credential)||!Files.isRegularFile(credential,LinkOption.NOFOLLOW_LINKS)||Files.size(credential)>128)
                throw new IOException("Local API credential unavailable");
            var client=new OxygenClient(URI.create("http://127.0.0.1:"+port),Files.readString(credential).strip(),true);
            try{if(!s(client.connect(),"server_instance").equals(instance))throw new IOException("Local Oxygen server identity changed");return client;}catch(IOException|InterruptedException|RuntimeException ex){client.close();throw ex;}
        }
        void requestStop()throws IOException{
            if(!running())return;
            // Server observes this local sentinel and runs its normal drain/close path.
            Files.writeString(directory.resolve("stop.request"),Long.toString(pid),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
        }
    }
    static Path credential(Path config)throws IOException{
        Path file=config.toRealPath();var row=read(file);
        Path profile=file.getParent().resolve(s(row,"profile",Path.of(System.getProperty("user.home"),".oxygen").toString())).normalize();
        return profile.resolve("oxygen-api.key");
    }
    static Session launch(Path jar,Path config,Path sessions,Duration timeout)throws IOException,InterruptedException{
        Path artifact=jar.toRealPath();if(!Files.isRegularFile(artifact))throw new IOException("Oxygen.jar not found");
        String executable=System.getProperty("os.name","").startsWith("Windows")?"java.exe":"java";
        return launchCommand(List.of(Path.of(System.getProperty("java.home"),"bin",executable).toString(),"-jar",artifact.toString()),config,sessions,timeout);
    }
    /** IDEA's Make output is the backend source of truth, not a stale packaged JAR. */
    static Session launchDevelopment(Path assets,Path config,Path sessions,Duration timeout)throws IOException,InterruptedException{
        Path root=assets.toRealPath();
        if(!Files.isDirectory(root.resolve("Prompts"))||!Files.isDirectory(root.resolve("web")))
            throw new IOException("Set IDEA working directory to the repository root");
        Path classes;
        try{classes=Path.of(OxygenMain.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toRealPath();}
        catch(java.net.URISyntaxException ex){throw new IOException("Cannot locate compiled Oxygen classes",ex);}
        String executable=System.getProperty("os.name","").startsWith("Windows")?"java.exe":"java";
        return launchCommand(List.of(Path.of(System.getProperty("java.home"),"bin",executable).toString(),
            "-Dchatterbox.assets="+root,"-cp",classes+File.pathSeparator+root,"chatterbox.OxygenMain"),config,sessions,timeout);
    }
    static Session launchCommand(List<String> prefix,Path config,Path sessions,Duration timeout)throws IOException,InterruptedException{
        Path cfg=config.toRealPath(),key=credential(cfg);Files.createDirectories(sessions);
        Path dir=Files.getFileStore(sessions).supportsFileAttributeView("posix")?
            Files.createTempDirectory(sessions,"oxygen-",PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))):
            Files.createTempDirectory(sessions,"oxygen-");
        dir=dir.toRealPath();
        var command=new ArrayList<>(prefix);command.addAll(List.of("--config",cfg.toString(),"--http","0","--control-dir",dir.toString()));
        var process=new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(dir.resolve("oxygen.log").toFile()).start();
        process.getOutputStream().close();
        long deadline=System.nanoTime()+timeout.toNanos();
        try{
            while(System.nanoTime()<deadline){
                if(!process.isAlive())throw new IOException("Oxygen exited during startup (exit "+process.exitValue()+"); see "+dir.resolve("oxygen.log"));
                if(Files.isRegularFile(dir.resolve("ready.json"),LinkOption.NOFOLLOW_LINKS)){
                    Session session=attach(dir,cfg);
                    if(session.pid()!=process.pid())throw new IOException("Unexpected Oxygen process identity");
                    try(var client=session.connect()){return session;}
                }
                Thread.sleep(100);
            }
            throw new IOException("Oxygen startup timed out; inspect "+dir.resolve("oxygen.log"));
        }catch(IOException|InterruptedException|RuntimeException ex){
            // Do not force-kill a backend that may already own the vault. Request
            // a normal stop even if it is still indexing; the child checks after boot.
            try{Files.writeString(dir.resolve("stop.request"),Long.toString(process.pid()),StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);}
            catch(IOException cleanup){ex.addSuppressed(cleanup);}
            throw ex;
        }
    }
    static Session attach(Path directory,Path config)throws IOException{
        Path dir=directory.toRealPath(),file=dir.resolve("ready.json");
        if(Files.isSymbolicLink(file)||!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)||Files.size(file)>4096)throw new IOException("Local Oxygen readiness record unavailable");
        var row=read(file);
        if(n(row,"version",0)!=1||!(row.get("pid") instanceof Number pid)||pid.longValue()<=0||
           !(row.get("port") instanceof Number port)||port.intValue()<1||port.intValue()>65535)
            throw new IOException("Invalid local Oxygen readiness record");
        if(!s(row,"config").equals(config.toRealPath().toString()))throw new IOException("Select the configuration used for this session");
        String instance=s(row,"instance");try{if(!UUID.fromString(instance).toString().equals(instance))throw new IllegalArgumentException();}catch(IllegalArgumentException ex){throw new IOException("Invalid server instance",ex);}
        return new Session(dir,credential(config),pid.longValue(),port.intValue(),instance,s(row,"started"));
    }
}
