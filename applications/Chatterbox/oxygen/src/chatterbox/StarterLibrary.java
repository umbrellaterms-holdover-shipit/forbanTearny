package chatterbox;

import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Optional, authored starter material. No model calls and no fake activity. */
final class StarterLibrary {
    static final String DEFAULT_FOLDER="Chatterbox guide";
    static final String HOME="Welcome.md";
    record Entry(String file,String text,String question){}
    record Result(String welcome,int created,int preserved,int questions){}
    static final List<Entry> ENTRIES=List.of(
        new Entry(HOME,"""
            # Welcome to Chatterbox

            This is a small library about curiosity, and a guide to using the application. These notes and questions were supplied with Chatterbox, not discovered by a model in your archive.

            You do not need a personal archive or an API key to read, write, follow links, browse Wikipedia or hear these starter questions with a working local speech engine.

            ## Choose a beginning

            - [Listen to questions](Listening.md): an ocean of overlapping thoughts.
            - [Explore a document](Reading.md): follow links, split your workspace and investigate a neighborhood.
            - [Talk to Chatterbox](Conversation.md): configure a model when you want to ask a question.
            - [Grow your library](Curiosity.md): start with Wikipedia or something you write yourself.
            - [Understand the machinery](Stewardship.md): Wander, ants, evidence, costs and privacy.

            There is no required order. Close this note whenever you like; it remains in your vault.
            """,""),
        new Entry("Listening.md","""
            # Listening

            Open Listen and press Play when speech is ready. Dots represent questions. Move using WASD or the global mouse joystick. Click a speaker to inspect its discovery; Shift-click requests manual playback. The field keeps playing when you switch tabs, and stops when you close it.

            Your mouse can move several independent fields at once. Each field can have its own filters, palette and volume. Pause ends that field's listening session. The session note is a list of encountered discoveries, not a generated summary.

            Settings offers local Windows speech or an installation of Piper or Kokoro. Use the speech test before rendering the catalog. You do not need OpenRouter to hear a question whose text already exists.

            ## Question

            What can we discover by listening to questions without trying to answer them?

            ## Related

            - [Reading](Reading.md)
            - [Curiosity](Curiosity.md)
            - [Welcome](Welcome.md)
            ""","What can we discover by listening to questions without trying to answer them?"),
        new Entry("Reading.md","""
            # Reading and exploring

            Follow a document link to read it in the same tab. Ctrl-click a link to collect another document in a background tab. Use the Workspace Layout menu to split the workspace, move tabs or maximize a pane.

            Discover opens a bounded graph around the current document. Select a connected note to preview it or recenter on it. Discuss opens a companion Chat with selected text or a bounded excerpt attached. Neither graph exploration nor preparing a chat requires a model call.

            Explicit navigation creates ordinary daily journal notes. A collection of open tabs is a different thing: a set of subjects you chose to keep nearby.

            ## Question

            What does a collection of open documents reveal that a single document cannot?

            ## Related

            - [Listening](Listening.md)
            - [Conversation](Conversation.md)
            - [Curiosity](Curiosity.md)
            ""","What does a collection of open documents reveal that a single document cannot?"),
        new Entry("Conversation.md","""
            # Conversation

            Chat is a place to express intent. Configure an OpenRouter key and model in Settings when you are ready to use it. Local speech has separate settings and can work without a model account.

            Open a new conversation, ask a question, or explicitly attach a document. Opening a note alone does not transmit it. Review attachments before sending; previously supplied context can remain in the conversation history.

            Conversations are recorded as linked Markdown. Save a useful response to a separate note if you want to keep it. Generated text is not automatically a verified or personally endorsed idea.

            The Investigate button prepares a directed operation from your draft; it requires separate authorization.

            ## Question

            When does a conversation become part of a library rather than something that disappears?

            ## Related

            - [Reading](Reading.md)
            - [Stewardship](Stewardship.md)
            ""","When does a conversation become part of a library rather than something that disappears?"),
        new Entry("Curiosity.md","""
            # Curiosity without a starting question

            A new vault can begin with a single note. You can also open a random Wikipedia article, follow an interesting link, and gradually accumulate an ordinary local library. Article retrieval requires internet access, but no model account.

            A local copy retains its source attribution and can be read offline. Optional speculative prefetch remains outside the vault until you choose to open an article.

            Try keeping two or three unrelated documents open. Read each one, then ask what they might have in common. This is an ordinary way to explore, even without an agent.

            ## Question

            How does the question you eventually ask depend on the path you took to reach it?

            ## Related

            - [Reading](Reading.md)
            - [Listening](Listening.md)
            - [Stewardship](Stewardship.md)
            ""","How does the question you eventually ask depend on the path you took to reach it?"),
        new Entry("Stewardship.md","""
            # Stewardship of a growing library

            Wander explores actual notes, follows links and makes new discoveries. It requires a configured model and explicit start. Ants remodel the graph through local decisions when you run them. Both may change the vault; keep backups of valuable material.

            Directed investigations read bounded excerpts and save separate reports with evidence. Choose a scope, model and round limit before authorizing. Reports are generated material, not guaranteed facts. You can read and review them like any other note.

            Model requests may cost money. Local navigation, writing, journals and playback do not require model calls. Settings shows usage records and generation limits; those limits are not a total spending cap.

            Your vault is a folder of Markdown files and attachments, with application metadata in .chatterbox. Keep the folder if you want to keep your library. Forgetting a remembered vault does not delete it.

            ## Question

            What kind of maintenance helps knowledge become more useful without making every idea conform?

            ## Related

            - [Conversation](Conversation.md)
            - [Curiosity](Curiosity.md)
            - [Welcome](Welcome.md)
            ""","What kind of maintenance helps knowledge become more useful without making every idea conform?")
    );
    static String path(String folder,String file){return folder.isBlank()?file:folder+"/"+file;}
    static Result install(Engine engine,String destination)throws IOException{
        Vault vault=engine.v;
        Path directory=Imports.destination(vault,destination);
        String folder=directory.toString().replace(java.io.File.separatorChar,'/');
        int created=0,preserved=0,questions=0;
        var changed=new ArrayList<String>();
        synchronized(vault){
            for(Entry entry:ENTRIES){
                String note=path(folder,entry.file());
                if(Files.exists(vault.path(note)))preserved++;
                else{vault.createUnindexed(note,entry.text());created++;}
                changed.add(note);
            }
            // Reindex all entries, including previously committed files after an interruption.
            vault.reindexChanged(changed);
            synchronized(engine){
                for(Entry entry:ENTRIES){
                    if(entry.question().isBlank())continue;
                    String note=path(folder,entry.file());
                    if(!vault.read(note).equals(entry.text()))continue;
                    if(engine.catalog().stream().anyMatch(row->Json.s(row,"note").equals(note)))continue;
                    if(engine.candidates(entry.question()).stream().anyMatch(q->Engine.norm(q).equals(Engine.norm(entry.question()))))continue;
                    engine.addQuestion(entry.question(),note);questions++;
                }
            }
        }
        return new Result(path(folder,HOME),created,preserved,questions);
    }
}
