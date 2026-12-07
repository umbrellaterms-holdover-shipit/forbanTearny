package chatterbox;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import javafx.application.Application;

/** Ordinary Java launcher, with a diagnostic for incomplete Windows SDKs. */
public final class Main {
    public static void main(String[] args) {
        if (System.getProperty("os.name", "").startsWith("Windows")) {
            List<Path> directories = Arrays.stream(System.getProperty("java.library.path", "")
                    .split(java.util.regex.Pattern.quote(File.pathSeparator)))
                    .filter(p -> !p.isBlank()).map(Path::of).toList();
            List<String> missing = List.of("glass.dll", "prism_sw.dll", "javafx_font.dll")
                    .stream().filter(name -> directories.stream()
                            .noneMatch(dir -> Files.isRegularFile(dir.resolve(name)))).toList();
            if (!missing.isEmpty()) {
                System.err.println("JavaFX native SDK is incomplete: " + missing);
                System.err.println("Copy all DLLs from the matching Windows JavaFX SDK bin folder into Lib/javafx or Lib/javafx/bin.");
                System.err.println("Native library search path: " + System.getProperty("java.library.path"));
                System.exit(1);
            }
        }
        if(args.length>0&&args[0].equals("--oxygen-client"))Application.launch(OxygenDesktop.class,Arrays.copyOfRange(args,1,args.length));
        else Application.launch(FxApp.class, args);
    }
}
