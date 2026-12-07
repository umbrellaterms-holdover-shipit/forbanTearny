package chatterbox;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import static chatterbox.Json.*;

/** Presentation settings belong to the client, not the backend or vault. */
final class RemoteReadingSettings {
    private final Path file;
    private SelectionSearchPolicy selection;
    RemoteReadingSettings(Path file){
        this.file=file;
        try{selection=SelectionSearchPolicy.from(read(file));}
        catch(Exception ex){selection=SelectionSearchPolicy.from(Map.of());}
    }
    SelectionSearchPolicy selection(){return selection;}
    void save(SelectionSearchPolicy value)throws IOException{
        var row=obj();value.apply(row);write(file,row);selection=value;
    }
    // The HTTP query length is bounded independently of the user's selection preference.
    boolean allows(String text){return selection.allows(text)&&text.length()<=300;}
}
