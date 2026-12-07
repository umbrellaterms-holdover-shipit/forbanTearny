package chatterbox;

import java.nio.file.Path;
import java.util.concurrent.*;
import javafx.application.Platform;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;

/** All staging and upload happen off the FX thread; stop means no next note. */
final class RemoteBulkPane extends BorderPane {
    private final OxygenClient client;private final Runnable changed;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"bulk-import");t.setDaemon(true);return t;});
    private final Button folder=new Button("Choose folder"),zip=new Button("Choose Markdown ZIP"),chat=new Button("Choose ChatGPT export"),start=new Button("Upload preview"),stop=new Button("Stop after current"),retry=new Button("Retry / continue"),clear=new Button("Discard plan");
    private final TextField prefix=new TextField("Imported");private final Label status=new Label("Choose a source to preview. Nothing is sent yet.");
    private final ListView<RemoteImportBatch.Entry> entries=new ListView<>();private final TextArea omissions=new TextArea();
    private RemoteImportBatch.Plan plan;private RemoteImportBatch.Upload upload;
    private boolean busy,disposed;private volatile boolean stopping;
    RemoteBulkPane(OxygenClient client,Runnable changed){
        this.client=client;this.changed=changed;getProperties().put("workspace.title","Batch import");
        omissions.setEditable(false);omissions.setWrapText(true);status.setWrapText(true);
        setTop(new VBox(6,new Label("Relative destination (blank merges into root)"),prefix,new FlowPane(6,5,folder,zip,chat,start,stop,retry,clear),status));
        var left=new VBox(5,new Label("Notes to create"),entries);VBox.setVgrow(entries,Priority.ALWAYS);
        var right=new VBox(5,new Label("Omitted entries"),omissions);VBox.setVgrow(omissions,Priority.ALWAYS);setCenter(new SplitPane(left,right));
        folder.setOnAction(e->{var chooser=new DirectoryChooser();var file=chooser.showDialog(getScene().getWindow());if(file!=null)preview(file.toPath(),false);});
        zip.setOnAction(e->{var chooser=new FileChooser();chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Markdown ZIP","*.zip","*.ZIP"));var file=chooser.showOpenDialog(getScene().getWindow());if(file!=null)preview(file.toPath(),true);});
        chat.setOnAction(e->{
            var chooser=new FileChooser();chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ChatGPT export","*.zip","*.ZIP","*.json","*.JSON"));
            var file=chooser.showOpenDialog(getScene().getWindow());if(file==null)return;
            var range=new TextInputDialog("0,100");range.setHeaderText("Conversation offset, count (1–1000). Large exports can be imported in successive windows.");
            range.showAndWait().ifPresent(value->{try{
                String[] parts=value.split(",");if(parts.length!=2)throw new NumberFormatException();
                int offset=Integer.parseInt(parts[0].strip()),count=Integer.parseInt(parts[1].strip());
                if(offset<0||count<1||count>1000)throw new NumberFormatException();previewExport(file.toPath(),offset,count);
            }catch(NumberFormatException ex){status.setText("Enter offset,count (for example 0,100)");}});
        });
        start.setOnAction(e->{if(plan!=null&&RemoteCommands.confirm("Upload "+plan.entries().size()+" Markdown notes ("+plan.bytes()+" source bytes) to this Oxygen vault? Existing notes are kept. Partial commits are possible.")){
            upload=new RemoteImportBatch.Upload(plan.entries());run();}});
        retry.setOnAction(e->run());stop.setOnAction(e->{stopping=true;status.setText("Stopping after current note…");stop.setDisable(true);});
        clear.setOnAction(e->{if(canDiscard())reset();});controls();
    }
    private boolean canDiscard(){return !busy&&(upload==null||upload.done()||RemoteCommands.confirm("Discard remaining plan and retry state? Already imported notes remain. An unresolved write may have committed."));}
    private void reset(){plan=null;upload=null;entries.getItems().clear();omissions.clear();status.setText("Choose a source to preview.");controls();}
    private void controls(){
        boolean has=plan!=null&&!plan.entries().isEmpty(),unfinished=upload!=null&&!upload.done();
        folder.setDisable(busy||unfinished);zip.setDisable(busy||unfinished);chat.setDisable(busy||unfinished);prefix.setDisable(busy||plan!=null);
        start.setDisable(busy||!has||upload!=null);retry.setDisable(busy||!unfinished);stop.setDisable(!busy||upload==null||stopping);
        clear.setDisable(busy||plan==null);
    }
    private void preview(Path source,boolean archive){
        if(busy||!canDiscard())return;String dest=prefix.getText();reset();busy=true;controls();status.setText("Preparing local preview…");
        worker.submit(()->{try{
            var value=archive?RemoteImportBatch.zip(source,dest):RemoteImportBatch.folder(source,dest);
            Platform.runLater(()->{if(disposed)return;busy=false;plan=value;entries.getItems().setAll(value.entries());omissions.setText(String.join("\n",value.omitted()));
                status.setText(value.entries().size()+" notes · "+value.bytes()+" bytes · "+value.omitted().size()+" omitted. No data sent.");controls();});
        }catch(Exception ex){Platform.runLater(()->{if(!disposed){busy=false;status.setText("Preview failed: "+ex.getMessage());controls();}});}});
    }
    private void previewExport(Path source,int offset,int count){
        if(busy||!canDiscard())return;String dest=prefix.getText();reset();busy=true;controls();status.setText("Converting selected export locally…");
        worker.submit(()->{try{
            var result=RemoteImportBatch.chatExport(source,dest,offset,count);var value=result.plan();
            Platform.runLater(()->{if(disposed)return;busy=false;plan=value;entries.getItems().setAll(value.entries());omissions.setText(String.join("\n",value.omitted()));
                status.setText(result.examined()+" conversations · "+value.entries().size()+" note parts · "+value.bytes()+" bytes · "+(result.more()?"next offset "+result.next():"end of export")+". Nothing sent.");controls();});
        }catch(Exception ex){Platform.runLater(()->{if(!disposed){busy=false;status.setText("Conversion failed: "+ex.getMessage());controls();}});}});
    }
    private void run(){
        if(busy||upload==null||upload.done())return;busy=true;stopping=false;controls();var batch=upload;
        worker.submit(()->{
            String failure="";
            try{while(!stopping&&!batch.done()){
                batch.step(client);
                int index=batch.index(),total=batch.size();
                Platform.runLater(()->{if(!disposed&&!stopping)status.setText("Processed "+index+" / "+total);});
            }}catch(Exception ex){failure="Stopped at "+batch.current()+" · "+ex.getMessage()+" · retry same receipt or discard";}
            String problem=failure;
            Platform.runLater(()->{if(disposed)return;busy=false;status.setText((problem.isBlank()?(batch.done()?"Finished":"Stopped"):problem)+" · "+batch.added()+" added · "+batch.conflicts()+" existing notes kept");controls();changed.run();});
        });
    }
    boolean mayClose(){return canDiscard();}
    void dispose(){disposed=true;stopping=true;worker.shutdownNow();}
}
