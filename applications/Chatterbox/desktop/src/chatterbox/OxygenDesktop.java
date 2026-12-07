package chatterbox;

import java.net.URI;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.*;
import static chatterbox.Json.*;

/** First opt-in API-only desktop surface. Legacy workspace remains available. */
public final class OxygenDesktop extends Application {
    private final ExecutorService io=Executors.newSingleThreadExecutor(r->{var t=new Thread(r,"desktop-oxygen");t.setDaemon(true);return t;});
    private final ScheduledExecutorService polls=Executors.newSingleThreadScheduledExecutor(r->{var t=new Thread(r,"desktop-poll");t.setDaemon(true);return t;});
    private volatile OxygenClient client;
    private volatile LocalOxygen.Session local;
    private volatile boolean closed;
    private volatile OxygenClient.Cursor cursor;
    private volatile DesktopSyncRecovery.Scope syncScope;
    private final DesktopSyncRecovery syncRecovery=new DesktopSyncRecovery(Path.of(System.getProperty("user.home"),".chatterbox-client","pending-sync.json"));
    private volatile long generation;
    private Stage stage;
    private final Label status=new Label("Disconnected"),detail=new Label();
    private final TextField endpoint=new TextField("http://127.0.0.1:8765"),configuration=new TextField(""),jar=new TextField("build/Oxygen.jar");
    private final Label selectedVault=new Label("No vault selected");
    private final Button vaultsButton=new Button("Vaults");
    private final DesktopVaults vaults=new DesktopVaults(Path.of(System.getProperty("user.home"),".chatterbox-client","vaults"));
    private boolean ideBackend;
    private final PasswordField token=new PasswordField();
    private final ComboBox<String> networkClass=new ComboBox<>();
    private volatile ExecutionPlacement.Link declaredLink=ExecutionPlacement.Link.DISCONNECTED;
    private final Path placementDirectory=Path.of(System.getProperty("user.home"),".chatterbox-client","placement-profile");
    private ExecutionPlacement.Conditions placementConditions(){
        Runtime vm=Runtime.getRuntime();
        long remaining=Math.max(0,vm.maxMemory()-vm.totalMemory()+vm.freeMemory());
        return new ExecutionPlacement.Conditions(declaredLink,true,false,false,remaining);
    }
    private final ListView<String> notes=new ListView<>(),events=new ListView<>();
    private final TextField search=new TextField();
    private final Button searchButton=new Button("Search"),newNote=new Button("New note");
    private final ListView<SearchResult> matches=new ListView<>();
    private final Map<String,RemoteNotePane> editors=new LinkedHashMap<>();
    private final Map<String,RemoteListenPane> listening=new LinkedHashMap<>();
    private final Button listenButton=new Button("New Listen field"),saveListenScope=new Button("Remember Listen source"),offlineListenButton=new Button("Offline Listen");
    private final DesktopListenSelection savedListen=new DesktopListenSelection(Path.of(System.getProperty("user.home"),".chatterbox-client","listen-selection-v1"));
    private RemoteListenPane offlineField;
    private GlobalJoystick joystick;
    private RemoteListeningAudio listeningAudio;
    private Path listeningState;
    private final BorderPane workspaceHost=new BorderPane();
    private WorkspacePane workspace;
    private RemoteGraphPane graph;
    private RemoteActivitiesPane activities;
    private final Button graphButton=new Button("Graph"),activitiesButton=new Button("Activities"),chatButton=new Button("Chats"),investigateButton=new Button("Investigate"),discussButton=new Button("Discuss active note");
    private RemoteChatHub chatHub;
    private RemoteInvestigationsPane investigations;
    private final Map<String,RemoteChatPane> chats=new LinkedHashMap<>();
    private long inquiryPoll,libraryPoll,operationsPoll;
    private RemoteLibraryPane library;
    private RemoteOperationsPane operations;
    private final Button libraryButton=new Button("Catalog & imports"),operationsButton=new Button("Settings & operations");
    private javafx.animation.Timeline visualTimer;
    private long activityPoll;
    private long searchTicket;
    private RemoteBulkPane bulk;
    private final Button bulkButton=new Button("Batch import"),readingButton=new Button("Reading preferences"),configButton=new Button("Local configuration"),placementButton=new Button("Execution placement"),syncButton=new Button("Synchronization");
    private final RemoteReadingSettings reading=new RemoteReadingSettings(Path.of(System.getProperty("user.home"),".chatterbox-client","reading.json"));
    private TabPane sidebarTabs;
    record SearchResult(String path,String excerpt){@Override public String toString(){return path+"\n"+excerpt;}}
    private final Button connect=new Button("Connect"),launch=new Button("Launch local Oxygen"),attach=new Button("Attach local session"),disconnect=new Button("Disconnect"),stop=new Button("Stop local Oxygen"),refresh=new Button("Refresh notes"),more=new Button("More notes");
    private int offset;private long noteListTicket;
    private void ui(Runnable action){Platform.runLater(()->{if(!closed)action.run();});}
    private void controls(boolean pending){
        boolean online=client!=null;
        boolean selected=!configuration.getText().isBlank();
        connect.setDisable(pending||online||local!=null&&local.running());
        launch.setDisable(pending||online||!selected);attach.setDisable(pending||online||!selected||local!=null&&local.running());
        vaultsButton.setDisable(pending||online);
        disconnect.setDisable(pending||!online);refresh.setDisable(pending||!online);more.setDisable(pending||!online);
        stop.setDisable(pending||local==null);search.setDisable(pending||!online);searchButton.setDisable(pending||!online);newNote.setDisable(pending||!online);graphButton.setDisable(pending||!online);activitiesButton.setDisable(pending||!online);chatButton.setDisable(pending||!online);investigateButton.setDisable(pending||!online);discussButton.setDisable(pending||!online);libraryButton.setDisable(pending||!online);operationsButton.setDisable(pending||!online);bulkButton.setDisable(pending||!online);configButton.setDisable(pending||online||!selected);listenButton.setDisable(pending||!online);saveListenScope.setDisable(pending||!online||syncScope==null||syncScope.endpoint().equals("local"));offlineListenButton.setDisable(pending||online||offlineField!=null);
    }
    @FunctionalInterface interface Connect{OxygenClient run()throws Exception;}
    private void connect(Connect action,boolean localConnection){
        controls(true);status.setText("Connecting to Oxygen…");long ticket=++generation;
        io.submit(()->{
            OxygenClient next=null;
            try{
                var policy=ExecutionPlacement.load(placementDirectory,ExecutionPlacement.Platform.DESKTOP);
                next=action.run();
                Map<String,Object> initial;OxygenClient.Cursor before;
                if(localConnection){
                    initial=next.connect();before=next.cursor();
                    var identity=next.get("/v1/identity");
                    if(!before.stream().equals(s(identity,"event_stream"))||!s(initial,"vault_id").equals(s(identity,"vault_id"))||
                       !s(initial,"replica_id").equals(s(identity,"replica_id")))throw new java.io.IOException("Vault identity changed during connection");
                    next.configureKnowledgePlacement(policy,this::placementConditions,identity);
                }else{
                    var selected=next.connectSelected(policy,this::placementConditions,true);
                    initial=selected.status();before=selected.cursor();
                }
                if(closed||generation!=ticket){next.close();return;}
                syncScope=new DesktopSyncRecovery.Scope(localConnection?"local":next.endpoint().toString(),s(initial,"vault_id"),s(initial,"replica_id"),before.stream());
                client=next;cursor=before;var established=next;
                ui(()->{if(client!=established)return;token.clear();closeOfflineListen();events.getItems().clear();showStatus(initial);installWorkspace(established,before.stream());controls(false);loadNotes(true);});
            }catch(Exception ex){
                if(next!=null)next.close();
                ui(()->{if(generation==ticket){status.setText("Connection failed");detail.setText(Objects.toString(ex.getMessage(),"Unknown error"));controls(false);}});
            }
        });
    }
    private void showStatus(Map<String,Object> row){
        status.setText("Oxygen · "+s(row,"state","unknown"));
        detail.setText(n(row,"indexed_notes",0)+" notes · "+n(row,"activities_running",0)+" running · "+n(row,"activities_queued",0)+" queued");
    }
    private void poll(){
        var active=client;var previous=cursor;if(active==null||previous==null||closed)return;
        try{
            var messages=new ArrayList<String>();var next=active.events(previous,row->messages.add(s(row,"type")+" · "+row.get("sequence")));
            var state=active.get("/v1/status");if(active!=client)return;cursor=next;
            ui(()->{if(active!=client)return;showStatus(state);events.getItems().addAll(messages);if(events.getItems().size()>200)events.getItems().remove(0,events.getItems().size()-200);});
        }catch(OxygenClient.Failure ex){
            if(ex.code.equals("vault_identity_changed"))ui(()->{if(active==client)status.setText("Vault identity changed · disconnect before reconnecting");});
            else if(ex.code.equals("resnapshot_required"))try{
                var next=active.cursor();if(active==client){cursor=next;ui(()->{events.getItems().clear();loadNotes(true);});}
            }catch(Exception ignored){}
            else ui(()->{if(active==client)status.setText("Connection interrupted · retrying");});
        }catch(Exception ex){ui(()->{if(active==client)status.setText("Connection interrupted · retrying");});}
    }
    private void loadNotes(boolean reset){
        var active=client;if(active==null)return;
        if(reset){offset=0;notes.getItems().clear();}
        int start=offset;long ticket=++noteListTicket;refresh.setDisable(true);more.setDisable(true);
        io.submit(()->{
            try{
                var page=active.get("/v1/notes",Map.of("offset",start,"limit",100));
                var items=list(page.get("items")).stream().map(Object::toString).toList();
                ui(()->{if(active!=client||ticket!=noteListTicket)return;notes.getItems().addAll(items);offset=n(page,"next_offset",start+items.size());refresh.setDisable(false);more.setDisable(page.get("next_offset")==null);});
            }catch(Exception ex){ui(()->{if(active==client&&ticket==noteListTicket){detail.setText("Note list unavailable");refresh.setDisable(false);}});}
        });
    }
    private void installWorkspace(OxygenClient active,String stream){
        Path layout=Path.of(System.getProperty("user.home"),".chatterbox-client","workspaces",stream+".json");
        listeningState=layout.resolveSibling(stream+"-listen");joystick=new GlobalJoystick();listeningAudio=new RemoteListeningAudio(active);
        workspace=new WorkspacePane(layout,ignored->{},key->{var view=editors.remove(key);if(view!=null)view.dispose();if(key.equals("graph")&&graph!=null){graph.dispose();graph=null;}if(key.equals("activities")&&activities!=null){activities.dispose();activities=null;}if(key.equals("chats")&&chatHub!=null){chatHub.dispose();chatHub=null;}if(key.equals("investigations")&&investigations!=null){investigations.dispose();investigations=null;}if(key.equals("library")&&library!=null){library.dispose();library=null;}if(key.equals("operations")&&operations!=null){operations.dispose();operations=null;}if(key.equals("bulk")&&bulk!=null){bulk.dispose();bulk=null;}var field=listening.remove(key);if(field!=null)field.dispose();var chat=chats.remove(key);if(chat!=null)chat.dispose();},ex->detail.setText("Workspace layout unavailable"));
        workspace.setCloseGuard(key->{var view=editors.get(key);if(view!=null)return view.mayClose();if(key.equals("graph")&&graph!=null)return graph.mayClose();if(key.equals("activities")&&activities!=null)return activities.mayClose();if(key.equals("chats")&&chatHub!=null)return chatHub.mayClose();if(key.equals("investigations")&&investigations!=null)return investigations.mayClose();if(key.equals("library")&&library!=null)return library.mayClose();if(key.equals("operations")&&operations!=null)return operations.mayClose();if(key.equals("bulk")&&bulk!=null)return bulk.mayClose();var chat=chats.get(key);return chat==null||chat.mayClose();});
        workspaceHost.setCenter(workspace);
        workspace.restore(key->Set.of("graph","activities","chats","investigations","library","operations","bulk").contains(key)||key.startsWith("note:")&&key.length()<=1030||key.matches("(chat|listen):[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"),key->{if(key.equals("graph"))return makeGraph(active);if(key.equals("activities"))return makeActivities(active);if(key.equals("chats"))return makeChatHub(active);if(key.equals("investigations"))return makeInvestigations(active);if(key.equals("library"))return makeLibrary(active);if(key.equals("operations"))return makeOperations(active);if(key.equals("bulk"))return makeBulk(active);if(key.startsWith("chat:"))return makeChat(active,key.substring(5));if(key.startsWith("listen:"))return makeListen(key);return makeNote(active,key.substring(5),false);});
    }
    private RemoteGraphPane makeGraph(OxygenClient active){graph=new RemoteGraphPane(active,io,this::readNote,this::openActivity);return graph;}
    private RemoteActivitiesPane makeActivities(OxygenClient active){activities=new RemoteActivitiesPane(active,io,this::readNote);return activities;}
    private void openGraph(){if(client==null||workspace==null)return;var tab=workspace.find("graph");if(tab!=null)workspace.select(tab);else workspace.open("graph",makeGraph(client),null,false);}
    private void openActivity(String id){if(client==null||workspace==null)return;var tab=workspace.find("activities");if(tab!=null)workspace.select(tab);else workspace.open("activities",makeActivities(client),null,false);if(activities!=null&&!id.isBlank())activities.select(id);}
    private RemoteChatHub makeChatHub(OxygenClient active){chatHub=new RemoteChatHub(active,io,this::openChat);return chatHub;}
    private RemoteInvestigationsPane makeInvestigations(OxygenClient active){investigations=new RemoteInvestigationsPane(active,io,()->editors.values().stream().map(RemoteNotePane::path).toList(),this::readNote,this::openActivity);return investigations;}
    private RemoteChatPane makeChat(OxygenClient active,String id){var view=new RemoteChatPane(active,io,id,this::readNote,this::openActivity);chats.put("chat:"+id,view);return view;}
    private void openChat(String id){if(client==null||workspace==null||!id.matches("[0-9a-f-]{36}"))return;String key="chat:"+id;var tab=workspace.find(key);if(tab!=null)workspace.select(tab);else workspace.open(key,makeChat(client,id),null,false);}
    private void openChatHub(){if(client==null||workspace==null)return;var tab=workspace.find("chats");if(tab!=null)workspace.select(tab);else workspace.open("chats",makeChatHub(client),null,false);}
    private void discuss(){if(workspace==null)return;var view=editors.get(workspace.selected());if(view==null){detail.setText("Select a note tab first");return;}
        try{var focus=view.discussion();openChatHub();if(chatHub!=null)chatHub.create(focus);}catch(IllegalStateException ex){detail.setText(ex.getMessage());}}
    private void openInvestigations(){if(client==null||workspace==null)return;var tab=workspace.find("investigations");if(tab!=null)workspace.select(tab);else workspace.open("investigations",makeInvestigations(client),null,false);}
    private RemoteListenPane makeListen(String key){
        String id=key.substring(7);var field=new RemoteListenPane(listeningAudio,joystick,id,listeningState.resolve(id+".json"),row->{
            String note=s(row,"note");
            var dialog=new Dialog<ButtonType>();dialog.setTitle("Speaker discovery");var question=new TextArea(s(row,"question"));question.setWrapText(true);question.setEditable(false);dialog.getDialogPane().setContent(question);
            var open=new ButtonType("Open source");if(!note.isBlank())dialog.getDialogPane().getButtonTypes().add(open);dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
            if(dialog.showAndWait().orElse(ButtonType.CLOSE)==open)readNote(note);
        },title->{var current=listening.get(key);if(workspace!=null&&current!=null)workspace.relabel(current,key,title);});
        listening.put(key,field);return field;
    }
    private void rememberListenSource(){
        var active=client;var bound=syncScope;
        if(active==null||bound==null||bound.endpoint().equals("local"))return;
        if(!RemoteCommands.confirm("Remember this verified remote Listen source for explicit offline use?\n"+bound.endpoint()+"\nStream: "+bound.stream()+"\nNo credentials or recordings will be downloaded by this action."))return;
        io.submit(()->{try{
            if(!bound.equals(selectedSyncScope(active)))throw new java.io.IOException("Selected session changed");
            var selection=new DesktopListenSelection.Selection(bound.endpoint(),bound.stream(),bound.vault(),bound.replica());
            savedListen.save(selection,active.voiceScope());
            ui(()->{if(client==active)detail.setText("Listen source remembered. Refresh and prepare recordings explicitly before disconnecting.");});
        }catch(Exception ex){ui(()->detail.setText("Listen source not saved: "+ex.getMessage()));}});
    }
    private void openOfflineListen(){
        if(client!=null||offlineField!=null)return;
        long ticket=++generation;controls(true);
        io.submit(()->{try{
            var selection=savedListen.load().orElseThrow(()->new java.io.IOException("No remembered remote Listen source"));
            ui(()->{
                if(ticket!=generation||client!=null)return;
                if(!RemoteCommands.confirm("Open only the remembered source's saved Listen catalog?\n"+selection.endpoint()+
                    "\nVault: "+selection.vault()+"\nReplica: "+selection.replica()+"\nStream: "+selection.stream()+
                    "\nOffline data may be stale. No remote discovery, refresh or download.")){controls(false);return;}
                io.submit(()->{
                    RemoteListeningAudio loaded=null;
                    try{
                        loaded=new RemoteListeningAudio(selection.scope());var audio=loaded;
                        if(closed){audio.close();return;}
                        Platform.runLater(()->{
                            if(closed||ticket!=generation||client!=null){audio.close();return;}
                            try{
                                listeningAudio=audio;joystick=new GlobalJoystick();
                                String id=UUID.nameUUIDFromBytes(("offline-listen:"+selection.scope()).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
                                Path state=Path.of(System.getProperty("user.home"),".chatterbox-client","offline-listen",selection.scope()+".json");
                                offlineField=new RemoteListenPane(audio,joystick,id,state,row->{
                                    var text=new TextArea(s(row,"question"));text.setEditable(false);text.setWrapText(true);
                                    var dialog=new Dialog<ButtonType>();dialog.setTitle("Saved question · stale");dialog.getDialogPane().setContent(text);
                                    dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);dialog.showAndWait();
                                },title->{});
                                var close=new Button("Close offline Listen");close.setOnAction(e->{closeOfflineListen();controls(false);});
                                var label=new Label("Offline · saved scope "+selection.endpoint()+" · no refresh or remote source access");label.setWrapText(true);
                                var holder=new VBox(8,new HBox(8,close,label),offlineField);VBox.setVgrow(offlineField,Priority.ALWAYS);
                                workspaceHost.setCenter(holder);offlineField.visible(true);status.setText("Disconnected · offline Listen");controls(false);
                            }catch(RuntimeException ex){if(offlineField!=null)closeOfflineListen();else{audio.close();listeningAudio=null;if(joystick!=null){joystick.close();joystick=null;}}detail.setText("Offline Listen could not open");controls(false);}
                        });
                    }catch(Exception ex){if(loaded!=null)loaded.close();ui(()->{if(ticket==generation){detail.setText("Offline Listen unavailable: "+ex.getMessage());controls(false);}});}
                });
            });
        }catch(Exception ex){ui(()->{if(ticket==generation){detail.setText("Offline Listen unavailable: "+ex.getMessage());controls(false);}});}});
    }
    private void closeOfflineListen(){
        if(offlineField==null)return;
        offlineField.dispose();offlineField=null;
        if(listeningAudio!=null){listeningAudio.close();listeningAudio=null;}
        if(joystick!=null){joystick.close();joystick=null;}
        workspaceHost.setCenter(null);status.setText("Disconnected");
    }
    private void openListen(){if(client==null||workspace==null||listening.size()>=8)return;String key="listen:"+UUID.randomUUID();workspace.open(key,makeListen(key),null,false);}
    private RemoteLibraryPane makeLibrary(OxygenClient active){library=new RemoteLibraryPane(active,io,this::readNote,this::openActivity,()->loadNotes(true));return library;}
    private RemoteOperationsPane makeOperations(OxygenClient active){operations=new RemoteOperationsPane(active,io);return operations;}
    private void openLibrary(){if(client==null||workspace==null)return;var tab=workspace.find("library");if(tab!=null)workspace.select(tab);else workspace.open("library",makeLibrary(client),null,false);}
    private void openOperations(){if(client==null||workspace==null)return;var tab=workspace.find("operations");if(tab!=null)workspace.select(tab);else workspace.open("operations",makeOperations(client),null,false);}
    private RemoteBulkPane makeBulk(OxygenClient active){bulk=new RemoteBulkPane(active,()->loadNotes(true));return bulk;}
    private void openBulk(){if(client==null||workspace==null)return;var tab=workspace.find("bulk");if(tab!=null)workspace.select(tab);else workspace.open("bulk",makeBulk(client),null,false);}
    private void chooseVault(){
        if(client!=null)return;
        if(local!=null&&local.running()){detail.setText("Stop the running local Oxygen before switching vaults, or reconnect to it.");return;}
        try{
            var dialog=new Dialog<ButtonType>();dialog.initOwner(stage);dialog.setTitle("Vaults");
            var list=new ListView<DesktopVaults.Entry>();list.getItems().setAll(vaults.entries());list.setPrefSize(560,240);
            var use=new ButtonType("Select vault",ButtonBar.ButtonData.OK_DONE);
            var existing=new ButtonType("Open existing folder",ButtonBar.ButtonData.OTHER);
            var create=new ButtonType("Create vault",ButtonBar.ButtonData.OTHER);
            var mock=new ButtonType("New mock vault",ButtonBar.ButtonData.OTHER);
            var info=new Label("Choose a registered vault or create one. New registrations start in mock mode. Selecting a folder does not copy, delete or start it.");
            info.setWrapText(true);
            dialog.getDialogPane().setContent(new VBox(10,info,list));
            dialog.getDialogPane().getButtonTypes().addAll(use,existing,create,mock,ButtonType.CANCEL);
            var select=dialog.getDialogPane().lookupButton(use);
            select.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
            if(!list.getItems().isEmpty())list.getSelectionModel().selectFirst();
            var choice=dialog.showAndWait().orElse(ButtonType.CANCEL);
            DesktopVaults.Entry entry=null;
            if(choice==use){var selected=list.getSelectionModel().getSelectedItem();if(selected!=null)entry=vaults.register(selected.vault());}
            else if(choice==existing){
                var picker=new DirectoryChooser();picker.setTitle("Choose an existing Markdown vault");var folder=picker.showDialog(stage);
                if(folder!=null)entry=vaults.register(folder.toPath());
            }else if(choice==create){
                var picker=new DirectoryChooser();picker.setTitle("Choose a parent folder for the new vault");var folder=picker.showDialog(stage);
                if(folder!=null){var name=new TextInputDialog("New vault");name.initOwner(stage);name.setTitle("Create vault");name.setHeaderText("Name of a new folder");
                    var value=name.showAndWait();if(value.isPresent())entry=vaults.create(folder.toPath(),value.get());}
            }else if(choice==mock)entry=vaults.mock();
            if(entry!=null)selectVault(entry);
        }catch(Exception ex){detail.setText("Vault selection failed: "+ex.getMessage());}
    }
    private void selectVault(DesktopVaults.Entry entry){
        configuration.setText(entry.config().toString());selectedVault.setText(entry.toString());
        detail.setText("Vault selected. Open selected vault to start local Oxygen.");controls(false);
    }
    private void launchLocal(){
        if(configuration.getText().isBlank()){chooseVault();return;}
        Path cfg=Path.of(configuration.getText()),artifact=Path.of(jar.getText());
        connect(()->{
            var policy=ExecutionPlacement.load(placementDirectory,ExecutionPlacement.Platform.DESKTOP);
            KnowledgeDispatch.authorizeHandshake(policy,placementConditions(),ExecutionPlacement.Site.LOCAL,true);
            if(local!=null&&local.running()){
                var existing=LocalOxygen.attach(local.directory(),cfg);return existing.connect();
            }
            Path sessions=Path.of(System.getProperty("user.home"),".chatterbox-client","sessions");
            local=ideBackend?LocalOxygen.launchDevelopment(Path.of(System.getProperty("chatterbox.assets",".")),cfg,sessions,Duration.ofMinutes(5)):
                LocalOxygen.launch(artifact,cfg,sessions,Duration.ofMinutes(5));
            return local.connect();
        },true);
    }
    private void configureLocal(){
        if(client!=null)return;
        if(local!=null&&local.running()){detail.setText("Stop the local Oxygen session before editing its configuration.");return;}
        Path path;try{path=Path.of(configuration.getText());}catch(RuntimeException ex){detail.setText("Invalid configuration path");return;}
        controls(true);
        io.submit(()->{try{var draft=LocalConfigEditor.open(path);ui(()->{controls(false);showConfig(draft);});}
            catch(Exception ex){ui(()->{controls(false);detail.setText("Cannot open configuration: "+ex.getMessage());});}});
    }
    private void showConfig(LocalConfigEditor.Draft draft){
        var engine=draft.engine();var limits=ConcurrencySettings.from(engine);
        var vault=new TextField(s(draft.raw(),"vault"));var profile=new TextField(s(draft.raw(),"profile",Path.of(System.getProperty("user.home"),".oxygen").toString()));var model=new TextField(s(engine,"model"));
        vault.setEditable(false);profile.setEditable(false);
        var workers=new TextField(Integer.toString(limits.workers()));var capacity=new TextField(Integer.toString(limits.capacity()));var inference=new TextField(Integer.toString(limits.inference()));
        var dialog=new Dialog<ButtonType>();dialog.setTitle("Local Oxygen configuration");
        dialog.getDialogPane().setContent(new VBox(6,new Label("Vault path"),vault,new Label("Machine profile (outside vault)"),profile,new Label("Model (blank uses default)"),model,
            new Label("Concurrent activity workers (1–100)"),workers,new Label("Admission capacity (workers–1000)"),capacity,new Label("Concurrent model requests (1–100)"),inference,
            new Label("Other settings are preserved. Changes apply on next launch. Keep provider keys in machine credential files, not this form.")));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);
        if(dialog.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;
        try{
            var next=new ConcurrencySettings(Integer.parseInt(workers.getText().strip()),Integer.parseInt(capacity.getText().strip()),Integer.parseInt(inference.getText().strip()));
            String v=vault.getText().strip(),p=profile.getText().strip(),m=model.getText().strip();controls(true);
            io.submit(()->{try{LocalConfigEditor.save(draft,v,p,m,next);ui(()->{configuration.setText(draft.path().toString());detail.setText("Local configuration saved for next launch.");controls(false);});}
                catch(Exception ex){ui(()->{detail.setText("Configuration not saved: "+ex.getMessage());controls(false);});}});
        }catch(IllegalArgumentException ex){detail.setText("Invalid concurrency settings: "+ex.getMessage());}
    }
    private void syncOverview(){
        var active=client;
        if(active==null){detail.setText("Connect to the selected runtime before recovering synchronization.");return;}
        io.submit(()->{try{
            var record=syncRecovery.load();
            ui(()->{if(client!=active)return;if(record==null)syncCheckpoints(active);else showSyncRecovery(active,record);});
        }catch(Exception ex){ui(()->{if(client==active)detail.setText("Sync recovery unavailable; saved data retained. "+ex.getMessage());});}});
    }
    private DesktopSyncRecovery.Scope selectedSyncScope(OxygenClient active)throws java.io.IOException{
        var scope=syncScope;var current=cursor;
        if(client!=active||scope==null||current==null||!scope.stream().equals(current.stream()))
            throw new java.io.IOException("Selected sync session changed");
        return scope;
    }
    private Map<String,Object> submitSync(OxygenClient active,OxygenClient.Command command)throws Exception{
        var scope=selectedSyncScope(active);
        return syncRecovery.submit(new DesktopSyncRecovery.Record(scope,command),c->{
            if(!scope.equals(selectedSyncScope(active)))throw new java.io.IOException("Selected sync session changed");
            return active.send(c);
        });
    }
    private void showSyncRecovery(OxygenClient active,DesktopSyncRecovery.Record record){
        var summary=new Label("Saved command: "+record.command().route()+"\nReceipt key: "+record.command().key()+
            "\nVault: "+record.scope().vault()+"\nReplica: "+record.scope().replica()+
            "\nThe outcome is unconfirmed. Retrying uses exactly the saved request; discarding does not cancel or undo it.");
        summary.setWrapText(true);
        var retry=new Button("Retry exact saved command");retry.setDisable(!record.scope().equals(syncScope));
        var discard=new Button("Discard saved retry");
        var inspect=new Button("Inspect checkpoints without retry");inspect.setOnAction(e->syncCheckpoints(active));
        retry.setOnAction(e->{
            if(!RemoteCommands.confirm("Retry the exact previously approved sync command on this selected replica?"))return;
            retry.setDisable(true);discard.setDisable(true);
            io.submit(()->{try{
                var result=syncRecovery.retry(record,selectedSyncScope(active),c->{
                    if(!record.scope().equals(selectedSyncScope(active)))throw new java.io.IOException("Selected sync session changed");
                    return active.send(c);
                });
                ui(()->{if(client==active){summary.setText(record.command().route().endsWith("/prepare")?syncPreparationText(result):
                     record.command().route().endsWith("/reanchor")?syncReanchorText(result):
                    "Local application confirmed. Peer not acknowledged.\nJournal: "+s(result,"mutation_id"));loadNotes(true);}});
            }catch(Exception ex){ui(()->{if(client==active){summary.setText("Outcome still unconfirmed; saved command retained. "+ex.getMessage());retry.setDisable(!record.scope().equals(syncScope));discard.setDisable(false);}});}});
        });
        discard.setOnAction(e->{
            if(!RemoteCommands.confirm("Discard the saved retry and its submitted choices? This is not cancellation or undo. Inspect the selected runtime before issuing another command."))return;
            retry.setDisable(true);discard.setDisable(true);
            io.submit(()->{try{syncRecovery.discard(record);ui(()->summary.setText("Retry discarded. No server state was changed."));}
                catch(Exception ex){ui(()->{summary.setText("Could not discard saved retry. "+ex.getMessage());discard.setDisable(false);});}});
        });
        showSyncDialog("Interrupted synchronization command",new VBox(8,summary,retry,discard,inspect));
    }
    private void syncCheckpoints(OxygenClient active){
        if(active==null){detail.setText("Open a local Oxygen session to inspect synchronization.");return;}
        io.submit(()->{
            try{
                var data=active.get("/v1/sync/status",Map.of("limit",64));
                var rows=list(data.get("items"));
                ui(()->{
                    if(client!=active)return;
                    var dialog=new Dialog<ButtonType>();dialog.setTitle("Synchronization · local checkpoints");
                    var content=new VBox(8,new Label("Logical vault: "+s(data,"vault_id")),new Label("Replica: "+s(data,"replica_id")),
                        new Label("Peer transport disabled. No transfer or pairing is initiated."));
                    if(rows.isEmpty())content.getChildren().add(new Label("No configured peer checkpoints."));
                    for(Object item:rows){
                        var row=map(item);String peer=s(row,"peer_replica");
                        var summary=new Label(peer+"\nLane: "+s(row,"direction")+" · retained conflicts: "+n(row,"retained_conflicts",0)+
                            "\nFrontier: "+s(row,"frontier","unavailable")+"\nPending operation: "+s(row,"pending_operation","none"));
                        summary.setWrapText(true);content.getChildren().add(summary);
                        var inspect=new Button("List retained conflict IDs");inspect.setOnAction(e->syncConflicts(active,peer));
                        inspect.setDisable(s(row,"direction").equals("unavailable"));content.getChildren().add(inspect);
                        var prepare=new Button("Prepare local changes");prepare.setDisable(!Set.of("idle","out").contains(s(row,"direction")));
                        prepare.setOnAction(e->{
                            if(!RemoteCommands.confirm("Scan this vault and stage the next exact change for this peer? Nothing is transmitted."))return;
                            prepare.setDisable(true);
                            io.submit(()->{try{
                                var receipt=submitSync(active,OxygenClient.Command.create("POST","/v1/sync/prepare",obj("peer",peer)));
                                if(!peer.equals(s(receipt,"peer_replica"))||b(receipt,"transferred"))throw new java.io.IOException("Unexpected staging receipt");
                                ui(()->{if(client==active){summary.setText(syncPreparationText(receipt));prepare.setDisable(false);}});
                            }catch(Exception ex){ui(()->{summary.setText("Preparation not confirmed. Reopen synchronization to recover the saved command or inspect pending state.\n"+ex.getMessage());prepare.setDisable(false);});}});
                        });content.getChildren().add(prepare);
                        String frontier=s(row,"frontier"),settlement=s(row,"last_settlement");
                        addReanchorControl(content,summary,active,peer,frontier,null,s(row,"direction"));
                        if(settlement.matches("[0-9a-f]{64}"))addReanchorControl(content,summary,active,peer,frontier,settlement,s(row,"direction"));
                    }
                    var scroll=new ScrollPane(content);scroll.setFitToWidth(true);scroll.setPrefViewportHeight(420);
                    dialog.getDialogPane().setContent(scroll);dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);dialog.showAndWait();
                });
            }catch(Exception ex){ui(()->{if(client==active)detail.setText("Synchronization unavailable: "+ex.getMessage());});}
        });
    }
    private void addReanchorControl(VBox content,Label summary,OxygenClient active,String peer,String frontier,String settlement,String direction){
        var button=new Button(settlement==null?"Reanchor clean capture":"Reanchor after recorded settlement");
        button.setDisable(!direction.equals("idle")||!frontier.matches("[0-9a-f]{64}"));
        button.setOnAction(e->{
            if(client!=active||!RemoteCommands.confirm("Reanchor local capture at exactly "+frontier+
                (settlement==null?"":"\nSettlement: "+settlement)+"\nOnly clean eligible capture is accepted. Nothing is transferred or acknowledged."))return;
            var body=obj("peer",peer,"expected_frontier",frontier);
            if(settlement!=null)body.put("settlement_digest",settlement);
            button.setDisable(true);
            io.submit(()->{try{
                var result=submitSync(active,OxygenClient.Command.create("POST","/v1/sync/reanchor",body));
                ui(()->{if(client==active)summary.setText(syncReanchorText(result));});
            }catch(Exception ex){ui(()->{if(client==active)summary.setText("Reanchor not confirmed. Reopen synchronization to inspect or recover the saved command.\n"+ex.getMessage());});}});
        });content.getChildren().add(button);
    }
    private String syncReanchorText(Map<String,Object> result){
        return "Local capture reanchored at "+s(result,"frontier")+".\nNothing transmitted or peer-acknowledged.";
    }
    private String syncPreparationText(Map<String,Object> result){
        if(!b(result,"staged"))return "No change staged. Nothing transmitted.";
        return "Staged operation: "+s(result,"pending_operation")+"\nAdd: "+n(result,"added",0)+" · Edit: "+n(result,"edited",0)+" · Delete: "+n(result,"deleted",0)+
            "\nUnique new content bytes: "+result.get("unique_content_bytes")+"\nTarget: "+s(result,"target")+"\nNothing transmitted.";
    }
    private void syncConflicts(OxygenClient active,String peer){syncConflicts(active,peer,0);}
    private void syncConflicts(OxygenClient active,String peer,int offset){
        io.submit(()->{try{
            var data=active.get("/v1/sync/conflicts",Map.of("peer",peer,"offset",offset,"limit",32));
            ui(()->{if(client!=active)return;
                var content=new VBox(6,new Label("Retained evidence (not necessarily unresolved)"));
                for(Object item:list(data.get("items"))){
                    String id=item.toString();var b=new Button(id);b.setOnAction(e->syncReview(active,peer,id,0));content.getChildren().add(b);
                }
                if(data.get("next_offset")!=null){var next=new Button("More conflicts");next.setOnAction(e->syncConflicts(active,peer,n(data,"next_offset",offset)));content.getChildren().add(next);}
                showSyncDialog("Conflict inventory",content);
            });
        }catch(Exception ex){ui(()->detail.setText("Conflict inventory unavailable: "+ex.getMessage()));}});
    }
    private void showSyncDialog(String title,javafx.scene.Node content){
        var scroll=new ScrollPane(content);scroll.setFitToWidth(true);scroll.setPrefViewportHeight(400);
        var dialog=new Dialog<ButtonType>();dialog.setTitle(title);dialog.getDialogPane().setContent(scroll);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);dialog.showAndWait();
    }
    private void syncReview(OxygenClient active,String peer,String id,int offset){
        io.submit(()->{try{
            var data=active.get("/v1/sync/conflict",Map.of("peer",peer,"id",id,"offset",offset,"limit",16));
            if(!id.equals(s(data,"conflict"))||!peer.equals(s(data,"peer")))throw new java.io.IOException("Conflict identity mismatch");
            ui(()->{if(client!=active)return;
                var content=new VBox(8,new Label("Read-only preserved versions · "+n(data,"total",0)+" paths"),
                    new Label("Case collisions: "+n(data,"case_collision_count",0)));
                for(Object raw:list(data.get("items"))){
                    var row=map(raw);String path=s(row,"path"),pathId=s(row,"path_id");
                    var label=new Label(path+" · "+s(row,"kind"));label.setWrapText(true);content.getChildren().add(label);
                    var versions=new HBox(6);
                    for(String side:List.of("base","local","incoming")){
                        var b=new Button(side+(row.get(side)==null?" (absent)":""));
                        b.setOnAction(e->syncPassage(active,peer,id,pathId,side,0));versions.getChildren().add(b);
                    }content.getChildren().add(versions);
                }
                if(data.get("next_offset")!=null){var b=new Button("More paths");b.setOnAction(e->syncReview(active,peer,id,n(data,"next_offset",offset)));content.getChildren().add(b);}
                var resolve=new Button("Create resolution draft");resolve.setOnAction(e->syncResolution(active,peer,id,0,new TreeMap<>()));content.getChildren().add(resolve);
                var statusButton=new Button("Inspect previous resolution digest");statusButton.setOnAction(e->{
                    var prompt=new TextInputDialog();prompt.setTitle("Resolution journal");prompt.setHeaderText("Enter the approved preview digest");
                    prompt.showAndWait().ifPresent(digest->resolutionStatus(active,peer,id,digest.strip()));
                });content.getChildren().add(statusButton);
                showSyncDialog("Three-way conflict review",content);
            });
        }catch(Exception ex){ui(()->detail.setText("Conflict review unavailable: "+ex.getMessage()));}});
    }
    private void syncResolution(OxygenClient active,String peer,String id,int offset,Map<String,Object> choices){
        io.submit(()->{try{
            var page=active.get("/v1/sync/conflict",Map.of("peer",peer,"id",id,"offset",offset,"limit",16));
            if(!id.equals(s(page,"conflict"))||!peer.equals(s(page,"peer")))throw new java.io.IOException("Conflict identity mismatch");
            ui(()->{if(client!=active)return;
                int total=n(page,"total",0);var content=new VBox(8,new Label("Choose every retained path. Nothing is applied."));
                var count=new Label(choices.size()+" / "+total+" decisions");
                content.getChildren().add(count);
                for(Object raw:list(page.get("items"))){
                    var row=map(raw);String pathId=s(row,"path_id");var label=new Label(s(row,"path")+" · "+s(row,"kind"));label.setWrapText(true);
                    var selected=new Label(choices.containsKey(pathId)?s(map(choices.get(pathId)),"side"):"Not chosen");
                    var choose=new Button("Choose version");choose.setOnAction(e->{
                        var options=new ChoiceDialog<String>("LOCAL",List.of("LOCAL","INCOMING","BASE","MERGED","DELETE"));options.setTitle("Resolution choice");
                        options.setHeaderText(s(row,"path"));options.showAndWait().ifPresent(side->{
                            var entry=obj("path_id",pathId,"side",side);
                            if(side.equals("MERGED")){
                                var edit=new Dialog<ButtonType>();edit.setTitle("Exact merged document text");
                                var text=new TextArea(choices.containsKey(pathId)?s(map(choices.get(pathId)),"text"):"");text.setWrapText(true);
                                edit.getDialogPane().setContent(text);edit.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);
                                if(edit.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;
                                entry.put("text",text.getText());
                            }
                            choices.put(pathId,entry);selected.setText(side);count.setText(choices.size()+" / "+total+" decisions");
                        });
                    });
                    content.getChildren().addAll(label,new HBox(8,selected,choose));
                }
                if(offset>0){var back=new Button("Previous paths");back.setOnAction(e->syncResolution(active,peer,id,Math.max(0,offset-16),choices));content.getChildren().add(back);}
                if(page.get("next_offset")!=null){var next=new Button("More paths");next.setOnAction(e->syncResolution(active,peer,id,n(page,"next_offset",offset),choices));content.getChildren().add(next);}
                var preview=new Button("Preview complete resolution");preview.setOnAction(e->{
                    if(choices.size()!=total){count.setText("Every path requires a choice");return;}
                    previewResolution(active,peer,id,new ArrayList<>(choices.values()));
                });content.getChildren().add(preview);
                showSyncDialog("Resolution draft (not saved)",content);
            });
        }catch(Exception ex){ui(()->detail.setText("Resolution draft unavailable: "+ex.getMessage()));}});
    }
    private void previewResolution(OxygenClient active,String peer,String id,List<Object> choices){
        io.submit(()->{try{
            var result=active.send(OxygenClient.Command.create("POST","/v1/sync/conflict/preview",obj("peer",peer,"id",id,"choices",choices)));
            if(!id.equals(s(result,"conflict"))||!peer.equals(s(result,"peer")))throw new java.io.IOException("Preview identity mismatch");
            ui(()->{if(client!=active)return;var label=new Label("Add: "+n(result,"added",0)+" · Edit: "+n(result,"edited",0)+" · Delete: "+n(result,"deleted",0)+
                "\nLane: "+s(result,"direction")+"\nTarget: "+s(result,"target")+"\nPreview: "+s(result,"preview_digest")+
                "\nNothing applied or acknowledged. Applying changes this replica only.");label.setWrapText(true);
                var content=new VBox(8,label);
                var apply=new Button("Apply to selected replica");apply.setDisable(!b(result,"idle_lane"));
                apply.setOnAction(e->{
                    if(!RemoteCommands.confirm("Apply this exact preview to the selected replica? Deletions are included. This does not acknowledge or settle the peer."))return;
                    apply.setDisable(true);
                    var command=OxygenClient.Command.create("POST","/v1/sync/conflict/apply",obj("peer",peer,"id",id,"choices",choices,"preview_digest",s(result,"preview_digest")));
                    io.submit(()->{try{
                        var receipt=submitSync(active,command);
                        if(!id.equals(s(receipt,"conflict"))||!peer.equals(s(receipt,"peer"))||!s(result,"preview_digest").equals(s(receipt,"preview_digest"))||!b(receipt,"applied"))
                            throw new java.io.IOException("Unexpected resolution receipt");
                        ui(()->{label.setText("Local application confirmed. Peer not acknowledged.\nJournal: "+s(receipt,"mutation_id"));loadNotes(true);});
                    }catch(Exception failure){ui(()->label.setText("Application not confirmed. Reopen synchronization for saved retry or inspect journal before further action.\nPreview: "+s(result,"preview_digest")));}});
                });
                var inspect=new Button("Inspect resolution journal");inspect.setOnAction(e->resolutionStatus(active,peer,id,s(result,"preview_digest")));
                content.getChildren().addAll(apply,inspect);showSyncDialog("Resolution preview",content);});
        }catch(Exception ex){ui(()->detail.setText("Resolution preview refused: "+ex.getMessage()));}});
    }
    private void resolutionStatus(OxygenClient active,String peer,String id,String digest){
        io.submit(()->{try{
            var data=active.get("/v1/sync/conflict/resolution-status",Map.of("peer",peer,"id",id,"preview_digest",digest));
            if(!id.equals(s(data,"conflict"))||!peer.equals(s(data,"peer"))||!digest.equals(s(data,"preview_digest")))throw new java.io.IOException("Resolution status mismatch");
            ui(()->{if(client==active){var label=new Label("Journal: "+s(data,"journal_state")+"\nFrontier: "+s(data,"frontier")+
                "\nAn applied journal confirms historical local application, not current content or peer settlement. Missing is not proof that no request is in flight.");label.setWrapText(true);showSyncDialog("Resolution journal",label);}});
        }catch(Exception ex){ui(()->detail.setText("Resolution status unavailable: "+ex.getMessage()));}});
    }
    private void syncPassage(OxygenClient active,String peer,String id,String pathId,String side,int offset){
        io.submit(()->{try{
            var data=active.get("/v1/sync/conflict/passage",Map.of("peer",peer,"id",id,"path_id",pathId,"side",side,"offset",offset));
            if(!id.equals(s(data,"conflict"))||!peer.equals(s(data,"peer"))||!pathId.equals(s(data,"path_id"))||!side.equals(s(data,"side"))||n(data,"start",-1)!=offset)
                throw new java.io.IOException("Conflict passage identity mismatch");
            ui(()->{if(client!=active)return;
                var text=new TextArea(b(data,"present")?s(data,"text"):"[Version absent]");text.setEditable(false);text.setWrapText(true);
                var content=new VBox(6,new Label(s(data,"path")+" · "+side),new Label(b(data,"present")?
                    n(data,"start",0)+"–"+n(data,"end",0)+" / "+n(data,"total",0)+" characters":"Document absent in this version"),text);
                if(data.get("next_offset")!=null){var next=new Button("Next passage");next.setOnAction(e->syncPassage(active,peer,id,pathId,side,n(data,"next_offset",offset)));content.getChildren().add(next);}
                showSyncDialog("Preserved "+side+" version",content);
            });
        }catch(Exception ex){ui(()->detail.setText("Version unavailable: "+ex.getMessage()));}});
    }

    private void placementPreferences(){
        io.submit(()->{
            try{var profile=ExecutionPlacement.load(placementDirectory,ExecutionPlacement.Platform.DESKTOP);
                ui(()->showPlacement(profile));}
            catch(Exception ex){ui(()->detail.setText("Cannot load placement policy: "+ex.getMessage()));}
        });
    }
    private void savePlacement(ExecutionPlacement.Profile profile){
        io.submit(()->{
            try{
                ExecutionPlacement.save(placementDirectory,profile);
                var active=client;if(active!=null)active.updateKnowledgePlacement(profile);
                ui(()->detail.setText("Placement saved · applies to subsequent routed requests"));
            }catch(Exception ex){ui(()->detail.setText("Placement change failed: "+ex.getMessage()));}
        });
    }
    private void showPlacement(ExecutionPlacement.Profile profile){
        var draft=new java.util.concurrent.atomic.AtomicReference<>(profile);
        var capability=new ComboBox<ExecutionPlacement.Capability>();capability.getItems().setAll(ExecutionPlacement.Capability.values());
        var preset=new ComboBox<String>();preset.getItems().setAll("Keep current","Device defaults","Independent","Hybrid","Server-heavy");preset.getSelectionModel().select(0);
        var replace=new Button("Replace draft with preset");
        var mode=new ComboBox<ExecutionPlacement.Mode>();mode.getItems().setAll(ExecutionPlacement.Mode.values());
        var network=new ComboBox<ExecutionPlacement.Network>();network.getItems().setAll(ExecutionPlacement.Network.values());
        var fallback=new CheckBox("Allow pre-dispatch fallback");var paid=new CheckBox("Permit separately authorized paid work");
        var background=new CheckBox("Allow background execution");var wake=new CheckBox("Permit separately authorized server wake");
        var transfer=new TextField();var memory=new TextField();var preview=new Label();preview.setWrapText(true);
        var message=new Label();message.setWrapText(true);
        Runnable render=()->{
            var cap=capability.getValue();if(cap==null)return;
            var rule=draft.get().rules().get(cap);
            mode.setValue(rule.policy().mode());network.setValue(rule.policy().network());fallback.setSelected(rule.policy().fallback());paid.setSelected(rule.policy().allowPaid());
            background.setSelected(rule.limits().allowBackground());wake.setSelected(rule.limits().allowWake());
            transfer.setText(Long.toString(rule.limits().maxTransferBytes()));memory.setText(Long.toString(rule.limits().maxLocalMemoryBytes()));
            var active=client;preview.setText(KnowledgeDispatch.sessionStatus(draft.get(),cap,placementConditions(),active==null?null:active.placementSite()));
            message.setText("Draft profile: "+draft.get().preset()+". Apply a rule to the draft before switching capabilities or saving.");
        };
        var apply=new Button("Apply rule to draft");
        apply.setOnAction(e->{try{
            var rule=new ExecutionPlacement.Rule(new ExecutionPlacement.Policy(mode.getValue(),fallback.isSelected(),network.getValue(),paid.isSelected()),
                new ExecutionPlacement.Limits(Long.parseLong(transfer.getText().strip()),Long.parseLong(memory.getText().strip()),background.isSelected(),wake.isSelected()));
            draft.set(draft.get().with(capability.getValue(),rule));render.run();
        }catch(RuntimeException ex){message.setText("Invalid rule: enter nonnegative whole-byte limits.");}});
        replace.setOnAction(e->{
            String value=preset.getValue();if(value.equals("Keep current"))return;
            var yes=new Alert(Alert.AlertType.CONFIRMATION,"Replace all capability rules in this draft?",ButtonType.OK,ButtonType.CANCEL);
            if(yes.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;
            draft.set(switch(value){
                case "Device defaults"->ExecutionPlacement.platformDefaults(ExecutionPlacement.Platform.DESKTOP);
                case "Independent"->ExecutionPlacement.profile(ExecutionPlacement.Preset.INDEPENDENT);
                case "Hybrid"->ExecutionPlacement.profile(ExecutionPlacement.Preset.HYBRID);
                default->ExecutionPlacement.profile(ExecutionPlacement.Preset.SERVER_HEAVY);
            });render.run();
        });
        capability.valueProperty().addListener((o,a,b)->render.run());capability.getSelectionModel().selectFirst();
        var dialog=new Dialog<ButtonType>();dialog.setTitle("Execution placement");
        dialog.getDialogPane().setContent(new VBox(7,new Label("Preset"),new HBox(6,preset,replace),new Label("Capability"),capability,
            new Label("Execution preference"),mode,new Label("Network allowance"),network,fallback,background,paid,wake,
            new Label("Maximum transfer bytes per request"),transfer,new Label("Maximum estimated local working-set bytes"),memory,apply,message,preview,
            new Label("Read routes, selected-session commands and desktop voice downloads are guarded. Upstream-dependent starts are refused until authorized dispatch is implemented.")));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);
        if(dialog.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK)savePlacement(draft.get());
    }
    private void readingPreferences(){
        var current=reading.selection();var enabled=new CheckBox("Search selected text automatically");var limited=new CheckBox("Limit automatic selection length");
        enabled.setSelected(current.enabled());limited.setSelected(current.limited());var max=new TextField(Integer.toString(current.maximum()));
        var dialog=new Dialog<ButtonType>();dialog.setTitle("Client reading preferences");dialog.getDialogPane().setContent(new VBox(8,enabled,limited,new Label("Maximum selection characters"),max,new Label("Oxygen search accepts at most 300 UTF-16 characters. Unsaved drafts are not searched automatically.")));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);
        if(dialog.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK)try{reading.save(new SelectionSearchPolicy(enabled.isSelected(),limited.isSelected(),Integer.parseInt(max.getText().strip())));}
        catch(Exception ex){detail.setText("Reading preference not saved: "+ex.getMessage());}
    }
    private RemoteNotePane makeNote(OxygenClient active,String path,boolean create){
        String key="note:"+path;
        var view=new RemoteNotePane(active,io,path,create,this::readNote,()->{},reading,selected->{if(workspace!=null&&key.equals(workspace.selected())){search.setText(selected);if(sidebarTabs!=null)sidebarTabs.getSelectionModel().select(1);search();}});
        editors.put(key,view);return view;
    }
    private void readNote(String path){
        var active=client;if(active==null||path==null||workspace==null)return;
        String key="note:"+path;
        var old=workspace.find(key);if(old!=null){workspace.select(old);return;}
        workspace.open(key,makeNote(active,path,false),null,false);
    }
    private void createNote(){
        var active=client;if(active==null||workspace==null)return;
        var dialog=new TextInputDialog("New note.md");dialog.setTitle("New note");dialog.setHeaderText("Relative Markdown path");
        dialog.showAndWait().ifPresent(path->{
            try{
                RemoteNote.create(path);String key="note:"+path;
                var old=workspace.find(key);if(old!=null){workspace.select(old);return;}
                workspace.open(key,makeNote(active,path,true),null,false);
            }catch(IllegalArgumentException ex){detail.setText(ex.getMessage());}
        });
    }
    private void search(){
        var active=client;String query=search.getText().strip();if(active==null||query.isBlank())return;if(query.length()>300){detail.setText("Search is limited to 300 characters");return;}
        long ticket=++searchTicket;matches.getItems().clear();
        io.submit(()->{try{
            var results=active.get("/v1/search",Map.of("q",query,"limit",50));
            var rows=new ArrayList<SearchResult>();
            for(Object item:list(results.get("items"))){var evidence=map(map(item).get("evidence"));String excerpt=s(evidence,"text").replaceAll("\\s+"," ");if(excerpt.length()>180)excerpt=excerpt.substring(0,180)+"…";rows.add(new SearchResult(s(evidence,"path"),excerpt));}
            ui(()->{if(active==client&&ticket==searchTicket)matches.getItems().setAll(rows);});
        }catch(Exception ex){ui(()->{if(active==client&&ticket==searchTicket)detail.setText("Search unavailable");});}});
    }
    private boolean mayDetach(){
        for(var view:List.copyOf(editors.values()))if(!view.mayClose())return false;if(graph!=null&&!graph.mayClose())return false;if(activities!=null&&!activities.mayClose())return false;if(chatHub!=null&&!chatHub.mayClose())return false;if(investigations!=null&&!investigations.mayClose())return false;if(library!=null&&!library.mayClose())return false;if(operations!=null&&!operations.mayClose())return false;if(bulk!=null&&!bulk.mayClose())return false;for(var chat:chats.values())if(!chat.mayClose())return false;return true;
    }
    private void closeWorkspace(){
        closeOfflineListen();
        for(var field:listening.values())field.dispose();listening.clear();if(listeningAudio!=null){listeningAudio.close();listeningAudio=null;}if(joystick!=null){joystick.close();joystick=null;}
        if(workspace!=null){workspace.flush();workspace.dispose();workspace=null;}
        for(var view:editors.values())view.dispose();editors.clear();if(graph!=null){graph.dispose();graph=null;}if(activities!=null){activities.dispose();activities=null;}if(chatHub!=null){chatHub.dispose();chatHub=null;}if(investigations!=null){investigations.dispose();investigations=null;}for(var chat:chats.values())chat.dispose();chats.clear();if(library!=null){library.dispose();library=null;}if(operations!=null){operations.dispose();operations=null;}if(bulk!=null){bulk.dispose();bulk=null;}workspaceHost.setCenter(null);
    }
    private void detach(){
        generation++;noteListTicket++;searchTicket++;closeWorkspace();
        var active=client;client=null;cursor=null;syncScope=null;if(active!=null)active.close();
        notes.getItems().clear();matches.getItems().clear();events.getItems().clear();status.setText("Disconnected · Oxygen continues independently");controls(false);
    }
    @Override public void start(Stage window){
        stage=window;token.setPromptText("Oxygen API key (not OpenRouter key)");detail.setWrapText(true);search.setPromptText("Search vault");
        String selectedConfig=getParameters().getNamed().get("config");
        ideBackend="true".equals(getParameters().getNamed().get("ide-backend"));
        if(selectedConfig!=null&&!selectedConfig.isBlank()){configuration.setText(selectedConfig);selectedVault.setText("Explicit configuration: "+selectedConfig);}
        launch.setText("Open selected vault");vaultsButton.setOnAction(e->chooseVault());
        networkClass.getItems().setAll("Unknown / offline","Metered","Unmetered");
        networkClass.getSelectionModel().select(0);
        networkClass.valueProperty().addListener((o,a,b)->declaredLink="Unmetered".equals(b)?ExecutionPlacement.Link.UNMETERED:
            "Metered".equals(b)?ExecutionPlacement.Link.METERED:ExecutionPlacement.Link.DISCONNECTED);
        networkClass.setTooltip(new Tooltip("Manually classify this connection. Unknown blocks remote knowledge requests. No network probes."));
        connect.setOnAction(ev->{String address=endpoint.getText().strip(),secret=token.getText().strip();connect(()->new OxygenClient(URI.create(address),secret),false);});
        launch.setOnAction(ev->launchLocal());
        attach.setOnAction(ev->{var chooser=new DirectoryChooser();chooser.setTitle("Select existing Oxygen session directory");var selected=chooser.showDialog(stage);
            if(selected!=null){Path cfg=Path.of(configuration.getText());connect(()->{local=LocalOxygen.attach(selected.toPath(),cfg);return local.connect();},true);}});
        disconnect.setOnAction(ev->{if(mayDetach())detach();});refresh.setOnAction(ev->loadNotes(true));more.setOnAction(ev->loadNotes(false));
        stop.setOnAction(ev->{var session=local;if(session==null)return;
            var confirmation=new Alert(Alert.AlertType.CONFIRMATION,"Stop this local Oxygen process? Its active work will be drained.",ButtonType.OK,ButtonType.CANCEL);
            if(confirmation.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK&&mayDetach()){detach();io.submit(()->{
                try{session.requestStop();
                    var handle=ProcessHandle.of(session.pid());
                    if(handle.isPresent()&&session.running())handle.get().onExit().get(30,TimeUnit.SECONDS);
                    if(!session.running()&&local==session)local=null;
                    ui(()->{status.setText("Local Oxygen stopped");controls(false);});}
                catch(java.util.concurrent.TimeoutException ex){ui(()->{status.setText("Stop requested · runtime still draining");controls(false);});}
                catch(Exception ex){ui(()->{status.setText("Stop request failed");controls(false);});}
            });}});
        notes.getSelectionModel().selectedItemProperty().addListener((o,a,b)->readNote(b));
        search.setOnAction(ev->search());searchButton.setOnAction(ev->search());newNote.setOnAction(ev->createNote());
        matches.setOnMouseClicked(ev->{if(ev.getClickCount()==2){var row=matches.getSelectionModel().getSelectedItem();if(row!=null)readNote(row.path());}});
        matches.setOnKeyPressed(ev->{if(ev.getCode()==javafx.scene.input.KeyCode.ENTER){var row=matches.getSelectionModel().getSelectedItem();if(row!=null)readNote(row.path());}});
        var top=new VBox(7,new Label("CHATTERBOX · Oxygen connection"),new HBox(8,new Label("Endpoint"),endpoint,token,connect),
            new HBox(8,new Label("External network allowance"),networkClass,new Label("Local Oxygen uses loopback IPC.")),
            new HBox(8,vaultsButton,selectedVault,configButton,launch,attach),
            new FlowPane(8,5,disconnect,stop,graphButton,activitiesButton,chatButton,discussButton,investigateButton,libraryButton,operationsButton,bulkButton,readingButton,placementButton,syncButton,listenButton,saveListenScope,offlineListenButton,status),detail);
        HBox.setHgrow(endpoint,Priority.ALWAYS);HBox.setHgrow(token,Priority.ALWAYS);
        var noteList=new VBox(6,new HBox(6,refresh,more,newNote),notes);VBox.setVgrow(notes,Priority.ALWAYS);
        var searchList=new VBox(6,new HBox(6,search,searchButton),matches);HBox.setHgrow(search,Priority.ALWAYS);VBox.setVgrow(matches,Priority.ALWAYS);
        var tabs=new TabPane(new Tab("Files",noteList),new Tab("Search",searchList));sidebarTabs=tabs;tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        var sidebar=new VBox(tabs);VBox.setVgrow(tabs,Priority.ALWAYS);
        var right=new VBox(6,new Label("Recent events"),events);VBox.setVgrow(events,Priority.ALWAYS);
        var split=new SplitPane(sidebar,workspaceHost,right);split.setDividerPositions(.25,.78);
        var root=new BorderPane(split);root.setTop(top);root.setPadding(new Insets(12));BorderPane.setMargin(top,new Insets(0,0,12,0));
        window.setTitle("Chatterbox · Oxygen client (preview)");var scene=new Scene(root,1280,800);var css=OxygenDesktop.class.getResource("/chatterbox.css");if(css!=null)scene.getStylesheets().add(css.toExternalForm());window.setScene(scene);
        window.setOnCloseRequest(ev->{if(!mayDetach())ev.consume();});
        controls(false);window.show();
        if(configuration.getText().isBlank()){
            if("true".equals(getParameters().getNamed().get("mock-vault")))Platform.runLater(()->{
                try{selectVault(vaults.mock());}catch(Exception ex){detail.setText("Mock vault unavailable: "+ex.getMessage());}
            });
            else Platform.runLater(this::chooseVault);
        }
        graphButton.setOnAction(e->openGraph());activitiesButton.setOnAction(e->openActivity(""));chatButton.setOnAction(e->openChatHub());discussButton.setOnAction(e->discuss());investigateButton.setOnAction(e->openInvestigations());libraryButton.setOnAction(e->openLibrary());operationsButton.setOnAction(e->openOperations());bulkButton.setOnAction(e->openBulk());readingButton.setOnAction(e->readingPreferences());placementButton.setOnAction(e->placementPreferences());syncButton.setOnAction(e->syncOverview());configButton.setOnAction(e->configureLocal());listenButton.setOnAction(e->openListen());saveListenScope.setOnAction(e->rememberListenSource());offlineListenButton.setOnAction(e->openOfflineListen());
        visualTimer=new javafx.animation.Timeline(new javafx.animation.KeyFrame(javafx.util.Duration.millis(250),e->{
            if(workspace==null)return;
            if(graph!=null&&workspace.isShowing("graph"))graph.tick();
            for(var entry:listening.entrySet())entry.getValue().visible(workspace.isShowing(entry.getKey()));
            if(library!=null&&workspace.isShowing("library")&&System.nanoTime()-libraryPoll>=5_000_000_000L){libraryPoll=System.nanoTime();library.tick();}
            if(operations!=null&&workspace.isShowing("operations")&&System.nanoTime()-operationsPoll>=5_000_000_000L){operationsPoll=System.nanoTime();operations.tick();}
            for(var entry:chats.entrySet())if(workspace.isShowing(entry.getKey()))entry.getValue().tick();
            if(investigations!=null&&workspace.isShowing("investigations")&&System.nanoTime()-inquiryPoll>=5_000_000_000L){inquiryPoll=System.nanoTime();investigations.tick();}
            if(activities!=null&&workspace.isShowing("activities")&&System.nanoTime()-activityPoll>=5_000_000_000L){activityPoll=System.nanoTime();activities.refreshVisible();}
        }));visualTimer.setCycleCount(javafx.animation.Animation.INDEFINITE);visualTimer.play();
        polls.scheduleWithFixedDelay(this::poll,1,2,TimeUnit.SECONDS);
    }
    @Override public void stop(){if(visualTimer!=null)visualTimer.stop();closeWorkspace();closed=true;generation++;var active=client;client=null;if(active!=null)active.close();polls.shutdownNow();io.shutdownNow();}
}
