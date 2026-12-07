package chatterbox;

import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.io.*;
import java.util.*;
import java.util.function.*;
import static chatterbox.Json.*;

/** A single conversation view; moving or hiding its tab never restarts the request. */
final class ChatPane extends BorderPane {
    private final Engine engine;
    private final ChatStore store;
    final String id;
    private final Supplier<List<ChatStore.Context>> openNotes;
    private final Consumer<String> titleChanged;
    private final Consumer<Exception> error;
    private final SelectionResults selection;
    private final NotePane transcript;
    private final TextArea live=new TextArea(),input=new TextArea();
    private final ComboBox<String> model=new ComboBox<>();
    private final Button investigate=new Button("Investigate…"),setup=new Button("Model setup");
    private final Button send=new Button("Send"),stop=new Button("Stop"),attach=new Button("Attach open note…"),all=new Button("Attach all open notes"),remove=new Button("Remove attachment…"),clear=new Button("Clear context");
    private final Label status=new Label(),attachments=new Label(),heading=new Label("Conversation");
    private final List<ChatStore.Context> context=new ArrayList<>();
    private boolean disposed;
    private ChatStore.Discussion discussion;
    private String initialDocument="";
    private final CheckBox related=new CheckBox("Include linked notes"),archiveNavigation=new CheckBox("Let Chat explore the archive");
    private final Label focusLabel=new Label();
    private ChatService.Handle run;
    private Consumer<ChatService.Event> observer;
    ChatPane(Engine engine,ChatStore store,String id,SelectionResults selection,
             Supplier<List<ChatStore.Context>> openNotes,BiConsumer<String,Boolean> follow,
             Consumer<String> titleChanged,Consumer<Exception> error)throws IOException{
        this.engine=engine;this.store=store;this.id=id;this.selection=selection;this.openNotes=openNotes;this.titleChanged=titleChanged;this.error=error;
        getStyleClass().add("chat-view");setMinWidth(150);
        var ongoing=engine.chat.open(id);discussion=store.discussion(id);archiveNavigation.setSelected(store.archiveEnabled(id));
        transcript=new NotePane(ChatStore.note(id),follow,()->{},()->{},text->{},selection);
        transcript.setTop(null);
        live.setEditable(false);live.setWrapText(true);live.getStyleClass().add("editor");
        input.setWrapText(true);input.setPrefRowCount(3);input.setPromptText("Talk to Chatterbox…");
        input.setOnKeyPressed(ev->{if(ev.getCode()==javafx.scene.input.KeyCode.ENTER&&ev.isControlDown()){submit();ev.consume();}});
        model.setEditable(true);String configured=s(engine.config,"model");
        model.getItems().setAll(engine.models.choices(configured).stream().map(ModelCatalog.Model::id).toList());
        var history=store.history(id);
        String last=history.stream().filter(m->!m.model().isBlank()).reduce((a,b)->b).map(ChatStore.Message::model).orElse(configured);
        model.setValue(last);model.setMaxWidth(Double.MAX_VALUE);
        Button showNote=new Button("Open transcript note");showNote.setOnAction(ev->follow.accept(id+".md",false));
        Button saveNote=new Button("Save selection / reply as note…");saveNote.setOnAction(ev->saveAsNote());
        heading.getStyleClass().add("view-heading");heading.setWrapText(true);
        TitledPane tools=new TitledPane("Model & transcript",new VBox(6,SettingsPane.help("Conversation model","Choose the model used for this conversation. Defaults to the application model."),model,new FlowPane(6,5,showNote,saveNote,buttonNavigationHistory())));
        tools.setAnimated(false);tools.setExpanded(false);
        VBox top=new VBox(6,heading,tools);top.setPadding(new Insets(10));setTop(top);
        attachments.setWrapText(true);status.setWrapText(true);attachments.getStyleClass().add("view-caption");status.getStyleClass().add("view-caption");send.getStyleClass().add("primary-action");
        send.setOnAction(ev->submit());stop.setOnAction(ev->cancel());investigate.setDisable(true);
        attach.setOnAction(ev->chooseContext());all.setOnAction(ev->{for(var item:openNotes.get())addContext(item);});
        clear.setOnAction(ev->{context.clear();updateContext();});remove.setOnAction(ev->removeContext());
        TitledPane contextTools=new TitledPane("Attach vault context",new FlowPane(6,5,attach,all,remove,clear));contextTools.setAnimated(false);contextTools.setExpanded(false);
        focusLabel.setWrapText(true);focusLabel.getStyleClass().add("view-caption");
        related.setTooltip(new Tooltip("Include bounded excerpts from real outgoing references and incoming links to the discussion note on each message. Off disables automatic linked excerpts; model-directed archive exploration is controlled separately."));
        related.setOnAction(ev->{if(discussion!=null)try{var next=new ChatStore.Discussion(discussion.path(),discussion.selection(),related.isSelected());store.setDiscussion(id,next);discussion=next;updateContext();}catch(IOException ex){related.setSelected(discussion.linked());error.accept(ex);}});
        archiveNavigation.setTooltip(new Tooltip("Allow read-only search, reading and following links anywhere in this vault. Up to three additional model requests per message; costs extra. Retrieved sources are saved with the conversation."));
        archiveNavigation.setOnAction(ev->{try{store.setArchiveEnabled(id,archiveNavigation.isSelected());}catch(IOException ex){archiveNavigation.setSelected(!archiveNavigation.isSelected());error.accept(ex);}});
        VBox bottom=new VBox(6,focusLabel,related,SettingsPane.help(archiveNavigation,"Allow Chat to choose its own archive evidence. Up to three additional paid navigation requests per message. No source edits, commands or web access."),attachments,contextTools,input,new FlowPane(8,5,send,stop,investigate,setup),status);
        bottom.setPadding(new Insets(8));setBottom(bottom);
        updateContext();render();controls();if(ongoing!=null)observe(ongoing);else if(discussion!=null&&history.isEmpty())setDraft(DiscussionContext.OPENING);
    }
    private Button buttonNavigationHistory(){
        Button button=new Button("Archive activity…");button.setOnAction(ev->{try{
            var rows=store.navigationHistory(id);var view=new TextArea(rows.isEmpty()?"No archive navigation yet.":String.join("\n\n",rows));view.setEditable(false);view.setWrapText(true);view.setPrefSize(620,420);
            Dialog<Void> dialog=new Dialog<>();dialog.initOwner(getScene().getWindow());dialog.setTitle("Archive activity");dialog.getDialogPane().setContent(view);dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);dialog.show();
        }catch(IOException ex){error.accept(ex);}});return button;
    }
    String key(){return "chat:"+id;}
    void refreshConfiguration(){if(disposed||run!=null)return;String selected=model.getEditor().getText().strip();String configured=s(engine.config,"model");model.getItems().setAll(engine.models.choices(configured).stream().map(ModelCatalog.Model::id).toList());model.setValue(selected.isBlank()?configured:selected);}
    void setSetupAction(Runnable action){setup.setOnAction(ev->action.run());}
    void setInvestigationAction(Consumer<String> action){investigate.setDisable(false);investigate.setOnAction(ev->action.accept(input.getText()));}
    void setDraft(String text){if(run==null&&!disposed)input.setText(text);}
    boolean generating(){return run!=null;}
    void startDiscussion(DiscussionContext.Source source)throws IOException{
        if(disposed||run!=null)return;
        discussion=new ChatStore.Discussion(source.path(),source.selection(),true);store.setDiscussion(id,discussion);store.setArchiveEnabled(id,true);archiveNavigation.setSelected(true);initialDocument=source.document();
        updateContext();render();setDraft(DiscussionContext.OPENING);submit();
    }
    void startQuestionDiscussion(String question){setDraft("Discuss this listening question with me:\n\n"+question);submit();}
    void addContext(ChatStore.Context value){
        if(value==null||value.text().isBlank())return;
        int budget=Math.max(1,n(engine.config,"note_context_chars",AppDefaults.PASSAGE));
        String text=value.text();
        if(text.length()>budget){int cut=budget;if(Character.isHighSurrogate(text.charAt(cut-1)))cut--;text=text.substring(0,cut)+"\n[Excerpt truncated]";}
        var item=new ChatStore.Context(value.path(),text);
        if(!context.contains(item))context.add(item);updateContext();
    }
    private void chooseContext(){
        var choices=openNotes.get();if(choices.isEmpty()){status.setText("Open a document first.");return;}
        List<String> labels=new ArrayList<>();for(int i=0;i<choices.size();i++)labels.add((i+1)+". "+choices.get(i).path());
        var dialog=new ChoiceDialog<>(labels.getFirst(),labels);
        dialog.initOwner(getScene().getWindow());dialog.setHeaderText("Attach an excerpt of an open document to the next message");
        dialog.showAndWait().ifPresent(label->addContext(choices.get(labels.indexOf(label))));
    }
    private void removeContext(){
        if(context.isEmpty())return;
        List<String> labels=new ArrayList<>();for(int i=0;i<context.size();i++)labels.add((i+1)+". "+context.get(i).path());
        var dialog=new ChoiceDialog<>(labels.getFirst(),labels);dialog.initOwner(getScene().getWindow());dialog.setHeaderText("Remove an attachment from the next message");
        dialog.showAndWait().ifPresent(label->{context.remove(labels.indexOf(label));updateContext();});
    }
    private void updateContext(){
        boolean focused=discussion!=null;focusLabel.setVisible(focused);focusLabel.setManaged(focused);related.setVisible(focused);related.setManaged(focused);
        if(focused){focusLabel.setText("Discussing: "+discussion.path()+(discussion.selection().isBlank()?"":" · selected passage"));related.setSelected(discussion.linked());}
        attachments.setText(context.isEmpty()?"No vault context attached":context.size()+" attached excerpt(s): "+String.join(" · ",context.stream().map(ChatStore.Context::path).toList()));
        clear.setDisable(context.isEmpty()||run!=null);remove.setDisable(context.isEmpty()||run!=null);
    }
    private void controls(){
        boolean busy=run!=null;send.setDisable(busy);stop.setDisable(!busy);input.setDisable(busy);model.setDisable(busy);
        related.setDisable(busy);archiveNavigation.setDisable(busy);attach.setDisable(busy);all.setDisable(busy);clear.setDisable(busy||context.isEmpty());remove.setDisable(busy||context.isEmpty());
    }
    private void render()throws IOException{
        var messages=store.history(id);var text=new StringBuilder();
        for(var m:messages){
            text.append("## ").append(m.role().equals("user")?"You":"Assistant").append("\n\n").append(m.text()).append("\n\n");
            if(!m.state().equals("complete"))text.append("_Generation ").append(m.state()).append("._\n\n");
            if(!m.context().isEmpty()){
                text.append("Attached context:\n");
                for(var c:m.context())text.append("- ").append(Vault.markdownLink(ChatStore.note(id),c.path(),c.path())).append("\n");
                text.append("\n");
            }
        }
        if(messages.isEmpty())text.append(discussion==null?"Start a conversation. Attach notes when you want to discuss them; no vault content is sent automatically.":"Discussion of "+Vault.markdownLink(ChatStore.note(id),discussion.path(),discussion.path())+". The focal note and enabled linked references will be supplied when you send.");
        String raw=text.toString();
        transcript.load(raw,MarkdownNote.withLinkTitles(MarkdownNote.parse(raw,"Chat"),ChatStore.note(id),selection.paths,selection.titles));
        setCenter(transcript);if(!transcript.reader.getItems().isEmpty())transcript.reader.scrollTo(transcript.reader.getItems().size()-1);
        String title=store.title(id);heading.setText(title);getProperties().put("workspace.title",title);titleChanged.accept(title);
    }
    private void saveAsNote(){
        if(run!=null){status.setText("Finish or stop generation first.");return;}
        try{
            String text=transcript.selectedText();
            if(text.isBlank())text=store.history(id).stream().filter(m->m.role().equals("assistant")&&!m.text().isBlank()).reduce((a,b)->b).map(ChatStore.Message::text).orElse("");
            if(text.isBlank()){status.setText("Select text or generate a response first.");return;}
            final String selected=text;
            var dialog=new TextInputDialog("Notes/Chat-"+UUID.randomUUID().toString().substring(0,8)+".md");
            dialog.initOwner(getScene().getWindow());dialog.setHeaderText("Save to a new note (relative path)");
            dialog.showAndWait().filter(p->!p.isBlank()).ifPresent(p->{
                String path=p.strip();if(!path.toLowerCase(Locale.ROOT).endsWith(".md"))path+=".md";
                try{
                    engine.v.create(path,selected+"\n\nSource: "+Vault.markdownLink(path,ChatStore.note(id),"Chat conversation")+"\n");
                    status.setText("Saved "+path);
                }catch(IOException|RuntimeException ex){error.accept(ex);}
            });
        }catch(IOException ex){error.accept(ex);}
    }
    private void submit(){
        if(disposed||run!=null)return;
        String prompt=input.getText().strip(),selected=model.getEditor().getText().strip();
        if(prompt.isBlank())return;
        try{observe(engine.chat.start(new ChatService.Request(id,prompt,selected,List.copyOf(context),initialDocument)));}
        catch(IOException|RuntimeException ex){status.setText(Objects.toString(ex.getMessage(),"Chat could not start"));}
    }
    private void observe(ChatService.Handle task){
        run=task;controls();setCenter(live);
        observer=event->Platform.runLater(()->{
            if(run!=task||disposed)return;
            if(event.committed()){
                input.clear();context.clear();initialDocument="";updateContext();
                try{String title=store.title(id);getProperties().put("workspace.title",title);titleChanged.accept(title);}catch(IOException ignored){}
            }
            live.setText("You\n\n"+task.prompt+"\n\nAssistant\n\n"+event.partial());
            live.positionCaret(live.getLength());status.setText(event.stage());
            if(event.done()){
                task.detach(observer);observer=null;run=null;
                try{render();}catch(IOException ex){error.accept(ex);}
                controls();
            }
        });
        task.observe(observer);
    }
    void cancel(){if(run!=null){status.setText("Stopping…");stop.setDisable(true);run.cancel();}}
    void dispose(){disposed=true;if(run!=null&&observer!=null)run.detach(observer);observer=null;run=null;transcript.dispose();}
}
