package chatterbox;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.collections.FXCollections;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.scene.Scene;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.stage.FileChooser;
import javafx.stage.DirectoryChooser;
import javafx.util.Duration;
import java.nio.file.*;
import java.io.IOException;
import java.util.*;
import static chatterbox.Json.*;

public final class FxApp extends Application {
    Map<String,Object> detachedConfig; Engine e; Vault v; Stage stage; GraphPane graph; SelectionResults selectionResults; BorderPane root; WorkspacePane workspace; GlobalJoystick joystickInput; FieldAudio fieldAudio; ExplorationRecords records; DiscoveryService discoveryService; WikipediaService wikipedia; InvestigationRunner investigations; InvestigationPane investigationPane; UnattendedWork unattended; UnattendedWork.Activity activitySources=new UnattendedWork.Activity(List.of(),""); UnattendedPane unattendedPane; String unattendedError=""; Timeline timer, liveTimer;
    TreeView<VaultTree.Entry> notes; ListView<QuestionRow> catalog, questionList;
    TextArea questionText; Label questionInfo; Button saveQuestion, previewQuestion, sourceQuestion, toggleQuestion, deleteQuestion;
    final QuestionPreview preview=new QuestionPreview(); boolean questionDirty, updatingQuestion, questionSaving;
    record QuestionRow(String id,String question,String note,boolean ready,boolean enabled) {public String toString(){return (enabled?(ready?"●  ":"○  "):"Disabled · ")+question.replaceAll("\\s+"," ");}}
    ListView<Vault.Hit> hits;
    TextField query;
    TextArea history; Label status, job;
    final Map<String,Editor> editors = new LinkedHashMap<>();
    Appearance.Theme theme=AppearancePane.load();
    final Map<String,DiscoveryPane> discoveries=new LinkedHashMap<>();
    final Map<String,ListenPane> listeningFields=new LinkedHashMap<>();
    static final String LEGACY_LISTEN_ID=UUID.nameUUIDFromBytes("Chatterbox legacy Listen".getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
    final Map<String,ChatPane> chats=new LinkedHashMap<>(); ChatStore chatStore; ListView<ChatStore.Summary> chatHistory;
    final Map<String,Node> pages = new HashMap<>(); final Map<String,Button> pageButtons = new HashMap<>();
    List<String> lastNotes = List.of(); Map<String,String> lastTitles=Map.of(); List<QuestionRow> lastCatalog = List.of(); boolean closing, refreshing, importing, refreshPending;
    Label homeStatus, homeMode, homeReadiness; Button homeExplore, homeListen, homePause;
    ListView<Engine.Trace> liveTrail; NotePane traceDetail; Label liveTitle, liveMetrics, traceTitle, latestQuestion, latestKind; CheckBox technicalEvents; Engine.Trace displayedTrace;
    ProgressIndicator liveSpinner; Button exploreOne, exploreBatch, explorePause; TextField batchCount; Slider shortRatio; CheckBox followLive, fastMode, shortenLong; Label mixLabel;
    long lastTrace=-1; boolean firstRefresh; SettingsPane settingsPane;
    record Editor(String id, NotePane pane, DocumentView view, String[] original) {boolean dirty(){return pane.loaded()&&!pane.text().equals(original[0]);}}
    SplitPane workspaceShell; VBox vaultSidebar; double sidebarWidth=.25; boolean sidebarShown=true; ToggleButton sidebarToggle; StackPane sidebarContent; ToggleButton filesMode,searchMode;
    @Override public void init() throws Exception {
        Path cfg = Path.of("app.json"); Path defaults=Path.of(System.getProperty("chatterbox.assets","."),"app.example.json"); if (!Files.exists(cfg) && Files.exists(defaults)) Files.copy(defaults,cfg);
        var conf=AppDefaults.apply(Files.exists(cfg)?Json.read(cfg):obj("vault","","mock",false));
        // The fixed fixture is only for automated tests, never for a desktop Wander.
        if(b(conf,"mock")){conf.put("mock",false);Json.write(cfg,conf);}
        String configured=s(conf,"vault","");var args=getParameters().getRaw();
        if(!args.isEmpty())configured=args.getFirst();
        detachedConfig=conf;
        if(!configured.isBlank()){Path selected=Path.of(configured);if(Files.isDirectory(selected)||!args.isEmpty()||configured.equals("demo-vault")){e=JvmOxygenHost.engine(new Vault(selected),conf);v=e.v;}else{remember(conf,selected.toAbsolutePath().normalize());conf.put("vault","");Json.write(cfg,conf);}}
    }
    @Override public void start(Stage window) {
        stage=window;if(e==null){showVaultManager();return;}detachedConfig=null;notes=new TreeView<>();catalog=new ListView<>();questionList=new ListView<>();questionDirty=false;updatingQuestion=false;questionSaving=false;hits=new ListView<>();query=new TextField();history=new TextArea();status=new Label("Ready");job=new Label("Idle");
        editors.values().forEach(ed->ed.pane().dispose());editors.clear();chats.values().forEach(ChatPane::dispose);chats.clear();chatStore=e.chat.store;chatHistory=null;pages.clear();pageButtons.clear();lastNotes=List.of();lastTitles=Map.of();lastCatalog=List.of();refreshing=false;importing=false;refreshPending=false;firstRefresh=true;lastTrace=-1;displayedTrace=null;root=new BorderPane(); root.getStyleClass().add("workspace");
        if(graph!=null)graph.dispose();if(selectionResults!=null)selectionResults.close();selectionResults=new SelectionResults(v,this::openHit);selectionResults.configure(e.config);graph=new GraphPane(e,this::open);joystickInput=new GlobalJoystick();Engine recordingEngine=e;records=new ExplorationRecords(v,java.time.Clock.systemDefaultZone(),ex->{recordingEngine.diagnostics.exception("exploration records",ex);Platform.runLater(()->{if(e==recordingEngine&&status!=null)status.setText("Exploration records: "+ex.getMessage());});});fieldAudio=new FieldAudio(e,records);discoveryService=new DiscoveryService(v);wikipedia=new WikipediaService(v,JvmWikipediaHost.create());investigations=new InvestigationRunner(e);investigationPane=null;unattended=null;activitySources=new UnattendedWork.Activity(List.of(),"");unattendedPane=null;unattendedError="";try{unattended=e.unattended(investigations);}catch(Exception ex){unattendedError=Objects.toString(ex.getMessage(),"Unattended state unavailable");e.diagnostics.exception("unattended initialization",ex);}discoveries.clear();listeningFields.clear(); pages.put("Start",home());pages.put("Graph",graph); initializeVaultSidebar(); pages.put("Wander",wander()); pages.put("Questions",questions()); settingsPane=new SettingsPane(e,()->{selectionResults.configure(e.config);fastMode.setSelected(e.fast());chats.values().forEach(ChatPane::refreshConfiguration);refresh();},this::error);settingsPane.getChildren().add(1,new AppearancePane(theme,this::applyAppearance,this::error)); ScrollPane settingsScroll=new ScrollPane(settingsPane);settingsScroll.setFitToWidth(true);pages.put("Settings",settingsScroll);
        Label brand=new Label("CHATTERBOX"); brand.getStyleClass().add("brand");
        sidebarToggle=new ToggleButton();sidebarToggle.getStyleClass().add("sidebar-toggle");
        var outline=new javafx.scene.shape.Rectangle(17,13);outline.setArcWidth(3);outline.setArcHeight(3);outline.getStyleClass().add("sidebar-symbol");
        var separator=new javafx.scene.shape.Line(5,0,5,13);separator.getStyleClass().add("sidebar-symbol");
        var symbol=new Pane(outline,separator);symbol.setMinSize(19,15);symbol.setPrefSize(19,15);symbol.setMaxSize(19,15);sidebarToggle.setGraphic(symbol);
        sidebarToggle.setOnAction(ev->toggleVaultSidebar());updateSidebarToggle();
        HBox header=new HBox(12,sidebarToggle,brand); header.getStyleClass().add("header");
        for(String page:List.of("Start","Graph","Wander","Investigate","Questions","Listen","Chat","Settings")){Button b=button(page,()->showPage(page));pageButtons.put(page,b);header.getChildren().add(b);}
        Region spacer=new Region();HBox.setHgrow(spacer,Priority.ALWAYS);MenuButton files=new MenuButton("Workspace");
        MenuItem openVault=new MenuItem("Open existing vault…"), copyVault=new MenuItem("Import vault into current…"), chat=new MenuItem("Import ChatGPT export…");
        openVault.setOnAction(ev->openVault());copyVault.setOnAction(ev->copyVault());chat.setOnAction(ev->importChatGPT());MenuItem startPage=new MenuItem("Start / overview");startPage.setOnAction(ev->showPage("Start"));Menu imports=new Menu("Import");MenuItem catalogImport=new MenuItem("Question catalog…");catalogImport.setOnAction(ev->importCatalog());imports.getItems().addAll(copyVault,chat,catalogImport);
        Menu maintenance=new Menu("Maintenance");MenuItem reindex=new MenuItem("Rebuild search index"),concordance=new MenuItem("Export concordance"),renderAudio=new MenuItem("Render missing audio");reindex.setOnAction(ev->rebuildIndex());concordance.setOnAction(ev->exportConcordance());renderAudio.setOnAction(ev->{Engine captured=e;Thread.startVirtualThread(captured::renderAll);});maintenance.getItems().addAll(reindex,concordance,renderAudio);MenuItem manage=new MenuItem("Manage vaults…"),createVault=new MenuItem("Create vault…"),closeVault=new MenuItem("Close vault");
        manage.setOnAction(ev->manageVaults());createVault.setOnAction(ev->createVault());closeVault.setOnAction(ev->closeVault());
        MenuItem journal=new MenuItem("Today's exploration journal");journal.setOnAction(ev->{String path=records.today();try{if(Files.isRegularFile(v.path(path)))open(path);else status.setText("Today's journal will appear after the first document visit.");}catch(IOException ex){error(ex);}});
        Menu internet=new Menu("Wikipedia");
        MenuItem randomArticle=new MenuItem("Random article");randomArticle.setOnAction(ev->randomWikipedia());
        MenuItem openArticle=new MenuItem("Open article by title or URL…");openArticle.setOnAction(ev->chooseWikipedia());
        CheckMenuItem prefetch=new CheckMenuItem("Prefetch visible links (unmetered only)");prefetch.setSelected(wikipedia.prefetchEnabled());
        prefetch.setOnAction(ev->{try{wikipedia.setPrefetch(prefetch.isSelected());}catch(IOException ex){prefetch.setSelected(wikipedia.prefetchEnabled());error(ex);}});
        CheckMenuItem prepareRandom=new CheckMenuItem("Prepare random articles (unmetered only)");prepareRandom.setSelected(wikipedia.randomPrefetchEnabled());
        prepareRandom.setOnAction(ev->{try{wikipedia.setRandomPrefetch(prepareRandom.isSelected());}catch(IOException ex){prepareRandom.setSelected(wikipedia.randomPrefetchEnabled());error(ex);}});
        MenuItem repairArticle=new MenuItem("Repair imported article…");repairArticle.setOnAction(ev->repairWikipedia());
        internet.getItems().addAll(randomArticle,openArticle,repairArticle,new SeparatorMenuItem(),prepareRandom,prefetch);
        MenuItem starter=new MenuItem("Install starter library…");starter.setOnAction(ev->installStarterLibrary());
        Menu intelligence=new Menu("Investigate");
        for(var operation:InvestigationPlan.Mode.values()){
            MenuItem action=new MenuItem(operation.label);action.setOnAction(ev->openInvestigation(operation,"",""));intelligence.getItems().add(action);
        }
        MenuItem unattendedMenu=new MenuItem("Unattended intelligence…");unattendedMenu.setOnAction(ev->showPage("Unattended"));
        files.getItems().addAll(startPage,manage,createVault,openVault,closeVault,journal,starter,new SeparatorMenuItem(),intelligence,unattendedMenu,internet,imports,maintenance);
        header.getChildren().addAll(spacer,files,new Label(v.root.getFileName().toString()));
        root.setTop(header); status.getStyleClass().add("status");root.setBottom(status);
        workspace=new WorkspacePane(v.meta.resolve("workspace.json"),this::workspaceChanged,this::workspaceClosed,ex->{status.setText("Workspace layout: "+ex.getMessage());e.diagnostics.exception("workspace layout",ex);});
        workspaceShell=new SplitPane();workspaceShell.setMinSize(0,0);if(sidebarShown){workspaceShell.getItems().addAll(vaultSidebar,workspace);workspaceShell.setDividerPositions(sidebarWidth);}else workspaceShell.getItems().add(workspace);root.setCenter(workspaceShell);workspace.setCloseGuard(this::mayCloseView);
        Menu layout=new Menu("Layout");
        MenuItem splitRight=new MenuItem("Split right"),splitBelow=new MenuItem("Split below"),moveTab=new MenuItem("Move selected view to next pane"),closeEmpty=new MenuItem("Close pane"),maximize=new MenuItem("Maximize / restore active pane");
        splitRight.setOnAction(ev->workspace.splitActive(Orientation.HORIZONTAL));splitBelow.setOnAction(ev->workspace.splitActive(Orientation.VERTICAL));moveTab.setOnAction(ev->workspace.moveToNext());closeEmpty.setOnAction(ev->workspace.closeActivePane());
        maximize.setOnAction(ev->workspace.toggleMaximize());MenuItem newField=new MenuItem("New listening field");newField.setOnAction(ev->newListen());MenuItem toggleSidebar=new MenuItem("Show / hide sidebar (Ctrl+B)");toggleSidebar.setOnAction(ev->toggleVaultSidebar());layout.getItems().addAll(splitRight,splitBelow,moveTab,closeEmpty,maximize,new SeparatorMenuItem(),toggleSidebar,newField);files.getItems().add(1,layout);
        Scene scene=new Scene(root,1280,850);var css=FxApp.class.getResource("/chatterbox.css");if(css!=null)scene.getStylesheets().add(css.toExternalForm());
        shortcut(scene,KeyCode.DIGIT1,()->showPage("Investigate"));shortcut(scene,KeyCode.DIGIT2,()->showPage("Wander"));shortcut(scene,KeyCode.DIGIT3,()->showPage("Listen"));shortcut(scene,KeyCode.DIGIT4,()->showPage("Chat"));
        shortcut(scene,KeyCode.S,()->{if(workspace.isSelected("Questions"))saveQuestionEdit();else saveCurrent();});shortcut(scene,KeyCode.N,this::newNote);shortcut(scene,KeyCode.O,this::focusVaultSearch);shortcut(scene,KeyCode.F,this::focusVaultSearch);shortcut(scene,KeyCode.B,this::toggleVaultSidebar);shortcut(scene,KeyCode.LEFT,()->navigateHistory(-1));shortcut(scene,KeyCode.RIGHT,()->navigateHistory(1));
        window.setScene(scene);applyAppearance(theme);window.setTitle("Chatterbox · "+v.root.getFileName());window.setMinWidth(860);window.setMinHeight(600);window.setOnCloseRequest(ev->{ev.consume();shutdown();});
        boolean restored=workspace.restore(this::knownView,this::pageContent);if(!restored)showPage("Start");else firstRefresh=false;for(var view:listeningFields.values())workspace.relabel(view,view.key(),view.title());refresh();timer=new Timeline(new KeyFrame(Duration.seconds(2),ev->{refresh();prefetchWikipedia();if(unattendedPane!=null&&workspace.isShowing("Unattended"))unattendedPane.refresh();}));timer.setCycleCount(Timeline.INDEFINITE);timer.play();liveTimer=new Timeline(new KeyFrame(Duration.millis(250),ev->refreshLive()));liveTimer.setCycleCount(Timeline.INDEFINITE);liveTimer.play();refreshLive();window.show();wikipedia.warmRandom();Engine warmed=e;Thread.startVirtualThread(warmed::renderAll);Thread.startVirtualThread(()->{long began=System.nanoTime();try{var cached=warmed.v.graphCache.refresh(warmed.v);warmed.v.graphCache.neighborhood(warmed.v);warmed.v.graphCache.layout(warmed.v,cached);warmed.diagnostics.write("graph_warm","elapsed_ms",Engine.ms(began),"notes",cached.data().docs().size(),"parsed",cached.parsed(),"reused",cached.reused());}catch(Exception ex){warmed.diagnostics.exception("graph warmup",ex);}warmed.v.warmSearchBuckets();warmed.v.saveWarmCache();});
    }
    void applyAppearance(Appearance.Theme value){
        theme=value;if(root!=null)root.setStyle(value.css());if(graph!=null)graph.setTheme(value);
        discoveries.values().forEach(view->view.setTheme(value));
    }
    void shortcut(Scene scene,KeyCode key,Runnable r){scene.getAccelerators().put(new KeyCodeCombination(key,KeyCombination.CONTROL_DOWN),r);}
    Button button(String label,Runnable r){var b=new Button(label);b.setOnAction(ev->r.run());return b;}
    HBox bar(Node... nodes){var h=new HBox(8,nodes);h.getStyleClass().add("toolbar");return h;}
    VBox section(String label,Node child){var l=new Label(label);l.getStyleClass().add("section-title");var b=new VBox(8,l,child);b.getStyleClass().add("section");VBox.setVgrow(child,Priority.ALWAYS);return b;}
    boolean knownView(String name){return Set.of("Start","Graph","Wander","Questions","Listen","Chat","Investigate","Unattended","Settings","Vault manager").contains(name)||validDocumentKey(name)||validListenKey(name)||knownDiscovery(name)||(name!=null&&name.startsWith("chat:")&&chatStore.exists(name.substring(5)));}
    Node pageContent(String name){
        if(name.equals("Investigate"))return investigationContent();
        if(name.equals("Unattended"))return pages.computeIfAbsent(name,k->{if(unattended==null)return new Label("Unattended work disabled: "+unattendedError);unattendedPane=new UnattendedPane(unattended,this::error);var scroll=new ScrollPane(unattendedPane);scroll.setFitToWidth(true);return scroll;});
        if(name.equals("Chat"))return pages.computeIfAbsent(name,k->chatLibrary());
        if(name.startsWith("chat:"))return chatContent(name.substring(5));
        if(knownDiscovery(name))return discoveryContent(name.substring(10),null);
        if(name.equals("Vault manager"))return pages.computeIfAbsent(name,k->vaultManagerContent());
        if(validDocumentKey(name)){String[] parts=name.split(":",3);return new DocumentView(parts[1],parts[2],"");}
        if(name.equals("Listen"))return listenContent(LEGACY_LISTEN_ID);
        if(validListenKey(name))return listenContent(name.substring(7));
        return pages.get(name);
    }
    static boolean validListenKey(String key){if(key==null||!key.startsWith("listen:"))return false;try{return UUID.fromString(key.substring(7)).toString().equals(key.substring(7));}catch(RuntimeException ex){return false;}}
    ListenPane listenContent(String id){
        ListenPane prior=listeningFields.get(id);if(prior!=null)return prior;
        ListenPane view=new ListenPane(e,fieldAudio,joystickInput,id,title->{ListenPane active=listeningFields.get(id);if(active!=null&&workspace!=null)workspace.relabel(active,active.key(),title);},this::newListen,this::open,speaker->newDiscovery(speaker.note(),speaker.question()));
        view.setOnboardingActions(this::installStarterLibrary,this::configureSpeech,()->showPage("Questions"));
        listeningFields.put(id,view);return view;
    }
    ListenPane newListen(){
        ListenPane view=listenContent(UUID.randomUUID().toString());workspace.open(view.key(),view);return view;
    }
    void showPage(String name){
        if(name.equals("Listen")){
            if(workspace.selectedContent() instanceof ListenPane)return;
            if(listeningFields.isEmpty()){newListen();return;}
            ListenPane view=listeningFields.values().stream().reduce((a,b)->b).orElseThrow();
            Tab existing=workspace.find(view.key());if(existing!=null)workspace.select(existing);else workspace.open(view.key(),view);
            return;
        }
        workspace.open(name,pageContent(name));
    }
    void workspaceChanged(String name){
        for(var view:listeningFields.values())view.field.setViewVisible(workspace.isShowing(view.key())||view.id.equals(LEGACY_LISTEN_ID)&&workspace.isShowing("Listen"));
        if(graph!=null){if(workspace.isShowing("Graph")){var ed=current();graph.enter(ed==null?"":ed.id());}else graph.leave();}
        if(selectionResults!=null)selectionResults.hide();
        pageButtons.forEach((p,b)->{b.getStyleClass().remove("selected-page");if(p.equals(name)||p.equals("Listen")&&validListenKey(name)||p.equals("Chat")&&name!=null&&name.startsWith("chat:"))b.getStyleClass().add("selected-page");});
        if("Settings".equals(name))settingsPane.enter();if("Chat".equals(name))refreshChatHistory();
    }
    boolean mayCloseView(String name){if(name!=null&&name.startsWith("chat:"))return true;if(!validDocumentKey(name))return true;Editor ed=editors.get(name.split(":",3)[1]);return ed==null||confirm(ed);}
    void workspaceClosed(String name){
        if(name.startsWith("discovery:")){DiscoveryPane pane=discoveries.remove(name.substring(10));if(pane!=null)pane.close();return;}
        if(name.startsWith("chat:")){ChatPane chat=chats.remove(name.substring(5));if(chat!=null)chat.dispose();return;}
        if(validDocumentKey(name)){Editor ed=editors.remove(name.split(":",3)[1]);if(ed!=null){ed.view().speech.close();ed.pane().dispose();}return;}
        if(name.equals("Listen")||validListenKey(name)){ListenPane view=listeningFields.remove(name.equals("Listen")?LEGACY_LISTEN_ID:name.substring(7));if(view!=null)view.close();return;}if(name.equals("Vault manager"))pages.remove(name);
    }
    void disposeWorkspace(){
        if(unattended!=null){unattended.close();unattended=null;}unattendedPane=null;
        editors.values().forEach(ed->ed.view().speech.close());chats.values().forEach(ChatPane::dispose);chats.clear();
        if(workspace!=null){saveSidebar();workspace.flush();workspace.dispose();}
        listeningFields.values().forEach(ListenPane::close);listeningFields.clear();
        if(joystickInput!=null){joystickInput.close();joystickInput=null;}
        if(fieldAudio!=null){fieldAudio.close();fieldAudio=null;}
        discoveries.values().forEach(DiscoveryPane::close);discoveries.clear();
        if(discoveryService!=null){discoveryService.close();discoveryService=null;}
        if(wikipedia!=null){wikipedia.close();wikipedia=null;}
        if(investigationPane!=null){investigationPane.dispose();investigationPane=null;}
        if(investigations!=null){investigations.close();investigations=null;}
        if(records!=null){records.close();records=null;}
    }
    boolean knownDiscovery(String name){
        if(name==null||!name.startsWith("discovery:"))return false;
        String id=name.substring(10);
        return DiscoveryPane.valid(id)&&Files.isRegularFile(DiscoveryPane.state(v,id));
    }
    DiscoveryPane discoveryContent(String id,DiscoveryPane.Seed seed){
        DiscoveryPane existing=discoveries.get(id);if(existing!=null)return existing;
        try{
            DiscoveryPane view=new DiscoveryPane(v,discoveryService,id,seed,
                    title->{var active=discoveries.get(id);if(active!=null&&workspace!=null)workspace.relabel(active,active.key(),title);},
                    this::open,(path,text)->{
                        if(path.isBlank())discussQuestion(text);
                        else discussNote(new DiscussionContext.Source(path,"",""));
                    },this::recordVisit,this::error);
            view.setTheme(theme);discoveries.put(id,view);return view;
        }catch(IOException|RuntimeException ex){error(ex);return null;}
    }
    void newDiscovery(String path,String question){
        if(discoveryService==null||closing||importing)return;
        DiscoveryPane view=discoveryContent(UUID.randomUUID().toString(),new DiscoveryPane.Seed(path,question));
        if(view!=null){workspace.open(view.key(),view);if(!path.isBlank())recordVisit(path);}
    }
    InvestigationPane investigationContent(){
        if(investigationPane==null)investigationPane=new InvestigationPane(e,investigations,
                ()->openDocumentTabs().stream().map(ExplorationRecords.OpenDocument::path).distinct().toList(),
                this::open,this::error);
        return investigationPane;
    }
    void openInvestigation(InvestigationPlan.Mode mode,String goal,String anchor){
        if(investigations==null||closing||importing)return;
        InvestigationPane pane=investigationContent();pane.prepare(mode,goal,anchor);showPage("Investigate");
    }
    Node chatLibrary(){
        chatHistory=new ListView<>();chatHistory.setPlaceholder(new Label("No conversations yet"));
        Button fresh=button("New chat",()->newChat(null,false));Button open=button("Open selected",this::openSelectedChat);
        chatHistory.setOnMouseClicked(ev->{if(ev.getClickCount()==2)openSelectedChat();});
        VBox box=new VBox(10,new Label("Conversations"),bar(fresh,open),chatHistory);
        box.setPadding(new Insets(14));VBox.setVgrow(chatHistory,Priority.ALWAYS);refreshChatHistory();return box;
    }
    void refreshChatHistory(){
        if(chatHistory==null||chatStore==null)return;
        try{var selected=chatHistory.getSelectionModel().getSelectedItem();chatHistory.getItems().setAll(chatStore.listChats());
            if(selected!=null)chatHistory.getItems().stream().filter(x->x.id().equals(selected.id())).findFirst().ifPresent(chatHistory.getSelectionModel()::select);
        }catch(IOException ex){error(ex);}
    }
    void openSelectedChat(){if(chatHistory==null)return;var selected=chatHistory.getSelectionModel().getSelectedItem();if(selected!=null)showPage("chat:"+selected.id());}
    List<ChatStore.Context> openChatContexts(){
        var contexts=new ArrayList<ChatStore.Context>();
        for(Editor ed:editors.values())if(ed.pane().loaded())contexts.add(new ChatStore.Context(ed.id(),ed.pane().text()));
        return contexts;
    }
    Node chatContent(String id){
        ChatPane existing=chats.get(id);if(existing!=null)return existing;
        try{
            ChatPane view=new ChatPane(e,chatStore,id,selectionResults,this::openChatContexts,
                    (target,background)->followChatLink(id,target,background),
                    title->{ChatPane active=chats.get(id);if(active!=null&&workspace!=null)workspace.relabel(active,active.key(),title);refreshChatHistory();},this::error);
            view.setSetupAction(this::configureModel);
            view.setInvestigationAction(goal->{
                String anchor="";try{if(Files.isRegularFile(v.path(ChatStore.note(id))))anchor=ChatStore.note(id);}catch(IOException ignored){}
                openInvestigation(InvestigationPlan.Mode.DIRECTED_WANDER,goal,anchor);
            });
            chats.put(id,view);return view;
        }catch(Exception ex){error(ex);return new Label("Could not open conversation: "+ex.getMessage());}
    }
    void followChatLink(String id,String target,boolean ctrlDown){
        LinkOpening opening=LinkOpening.choose(e.config,ctrlDown);
        Tab origin=workspace.find("chat:"+id);if(origin==null)return;
        var article=WikipediaLinks.article(target);if(article!=null){openWikipedia(article,null,origin,opening);return;}
        if(target.matches("(?i)^https?://.*")){try{getHostServices().showDocument(target);}catch(Exception ex){error(ex);}return;}
        Vault captured=v;var known=lastNotes;
        Thread.startVirtualThread(()->{try{
            var dest=MarkdownNote.resolve(ChatStore.note(id),target,known,false);
            if(dest==null||!Files.isRegularFile(captured.path(dest.path())))dest=MarkdownNote.resolve(ChatStore.note(id),target,captured.notes(true));
            var found=dest!=null&&Files.isRegularFile(captured.path(dest.path()))?dest:null;
            Platform.runLater(()->{if(v!=captured||closing||importing||workspace==null||origin.getTabPane()==null)return;if(found==null){status.setText("Link not found: "+target);return;}openLinkedDocument(null,origin,found.path(),found.anchor(),opening);});
        }catch(Exception ex){Platform.runLater(()->{if(v==captured&&!closing)status.setText("Could not resolve chat link: "+target);});}});
    }
    void newChat(ChatStore.Context context,boolean companion){newChat(context,companion,"");}
    void newChat(ChatStore.Context context,boolean companion,String draft){
        try{
            String id=chatStore.create();Node node=chatContent(id);
            if(!(node instanceof ChatPane chat))return;
            if(context!=null)chat.addContext(context);
            if(!draft.isBlank())chat.setDraft(draft);
            if(companion)workspace.splitActive(Orientation.HORIZONTAL);
            workspace.open(chat.key(),chat);refreshChatHistory();
        }catch(Exception ex){error(ex);}
    }
    void discussNote(DiscussionContext.Source source){
        try{
            String id=chatStore.create();Node node=chatContent(id);
            if(!(node instanceof ChatPane chat))return;
            workspace.splitActive(Orientation.HORIZONTAL);workspace.open(chat.key(),chat);
            chat.startDiscussion(source);refreshChatHistory();
        }catch(Exception ex){error(ex);}
    }
    void discussQuestion(String question){
        try{
            String id=chatStore.create();Node node=chatContent(id);
            if(!(node instanceof ChatPane chat))return;
            workspace.splitActive(Orientation.HORIZONTAL);workspace.open(chat.key(),chat);
            chat.startQuestionDiscussion(question);refreshChatHistory();
        }catch(Exception ex){error(ex);}
    }
    boolean humanWorkPending(){return closing||importing||questionSaving||questionDirty||editors.values().stream().anyMatch(Editor::dirty)||(e!=null&&e.chat.running());}
    UnattendedWork.Activity recentActivitySources(){return activitySources;}
    static UnattendedWork.Activity collectActivity(Vault vault,List<String> notes){return UnattendedWork.collectActivity(vault,notes);}
    boolean chatsIdle(){
        if(unattended!=null&&unattended.running()){status.setText("Pause unattended intelligence and let its active operation finish before changing vaults or exiting.");return false;}
        if(e!=null&&e.spatialAnts.busy()){status.setText("Wait for the current ant decision to finish before changing vaults or exiting.");return false;}
        if(investigations!=null&&investigations.running()){status.setText("Stop the active investigation before closing or switching the vault.");return false;}
        if(e==null||!e.chat.running())return true;
        status.setText("Wait for active chat responses to finish, or reopen their tabs to stop them, before closing or switching the vault.");return false;
    }
    void initializeVaultSidebar(){
        sidebarShown=true;sidebarWidth=.25;
        try{var stored=Json.read(v.meta.resolve("sidebar.json"));sidebarShown=!Boolean.FALSE.equals(stored.get("shown"));if(stored.get("width") instanceof Number n&&Double.isFinite(n.doubleValue()))sidebarWidth=Math.max(.10,Math.min(.75,n.doubleValue()));}catch(Exception ignored){}
        query.setPromptText("Search notes");query.setOnAction(ev->search());
        notes.setShowRoot(false);notes.setRoot(new TreeItem<>(VaultTree.build(List.of())));notes.getRoot().setExpanded(true);
        notes.setCellFactory(tree->new TreeCell<>(){@Override protected void updateItem(VaultTree.Entry entry,boolean empty){super.updateItem(entry,empty);setText(empty||entry==null?null:entry.folder()?entry.name():noteDisplayName(entry.path()));setTooltip(empty||entry==null?null:new Tooltip(entry.path()));}});
        notes.getSelectionModel().selectedItemProperty().addListener((o,old,next)->{if(!refreshing&&next!=null&&!next.getValue().folder())open(next.getValue().path());});
        hits.setPlaceholder(new Label("Search the vault"));
        hits.setCellFactory(l->new ListCell<>(){@Override protected void updateItem(Vault.Hit h,boolean empty){super.updateItem(h,empty);setText(null);setGraphic(null);if(!empty&&h!=null){Label title=new Label(noteDisplayName(h.path()));title.getStyleClass().add("search-hit-title");Label excerpt=new Label(h.excerpt().replaceAll("\\s+"," "));excerpt.setWrapText(true);excerpt.getStyleClass().add("search-hit-excerpt");excerpt.maxWidthProperty().bind(widthProperty().subtract(32));setGraphic(new VBox(4,title,excerpt));setTooltip(new Tooltip(h.path()));}}});
        hits.setOnMouseClicked(ev->{if(ev.getClickCount()==1&&hits.getSelectionModel().getSelectedItem()!=null)openHit(hits.getSelectionModel().getSelectedItem());});
        hits.setOnKeyPressed(ev->{if(ev.getCode()==KeyCode.ENTER&&hits.getSelectionModel().getSelectedItem()!=null)openHit(hits.getSelectionModel().getSelectedItem());});
        filesMode=new ToggleButton("Files");searchMode=new ToggleButton("Search");ToggleGroup views=new ToggleGroup();filesMode.setToggleGroup(views);searchMode.setToggleGroup(views);filesMode.setSelected(true);
        filesMode.setOnAction(ev->{filesMode.setSelected(true);sidebarContent.getChildren().setAll(notes);});
        VBox searchPane=new VBox(8,query,hits);VBox.setVgrow(hits,Priority.ALWAYS);
        searchMode.setOnAction(ev->{searchMode.setSelected(true);sidebarContent.getChildren().setAll(searchPane);query.requestFocus();});
        sidebarContent=new StackPane(notes);VBox.setVgrow(sidebarContent,Priority.ALWAYS);vaultSidebar=new VBox(8,new HBox(6,filesMode,searchMode),sidebarContent);vaultSidebar.getStyleClass().add("vault-sidebar");vaultSidebar.setMinWidth(150);vaultSidebar.setPrefWidth(265);
        Button fresh=button("+ New note",this::newNote);fresh.setMaxWidth(Double.MAX_VALUE);vaultSidebar.getChildren().add(0,fresh);

    }
    void updateSidebarToggle(){
        if(sidebarToggle==null)return;
        sidebarToggle.setSelected(sidebarShown);String label=sidebarShown?"Hide sidebar (Ctrl+B)":"Show sidebar (Ctrl+B)";
        sidebarToggle.setAccessibleText(label);sidebarToggle.setTooltip(new Tooltip(label));
    }
    void saveSidebar(){
        if(v==null)return;
        if(sidebarShown&&workspaceShell!=null&&workspaceShell.getDividerPositions().length>0)sidebarWidth=workspaceShell.getDividerPositions()[0];
        try{Json.write(v.meta.resolve("sidebar.json"),obj("shown",sidebarShown,"width",sidebarWidth));}
        catch(IOException ex){e.diagnostics.exception("sidebar layout",ex);}
    }
    void toggleVaultSidebar(){
        if(workspaceShell==null)return;
        if(sidebarShown){
            if(workspaceShell.getDividerPositions().length>0)sidebarWidth=workspaceShell.getDividerPositions()[0];
            workspaceShell.getItems().remove(vaultSidebar);sidebarShown=false;
        }else{
            workspaceShell.getItems().add(0,vaultSidebar);workspaceShell.setDividerPositions(sidebarWidth);sidebarShown=true;
        }
        updateSidebarToggle();saveSidebar();
    }
    void focusVaultSearch(){if(!sidebarShown)toggleVaultSidebar();searchMode.fire();}
    
    Node wander(){
        liveTitle=new Label("Ready to explore");liveTitle.getStyleClass().add("wander-status");liveTitle.setMaxWidth(Double.MAX_VALUE);HBox.setHgrow(liveTitle,Priority.ALWAYS);
        liveMetrics=new Label();liveMetrics.getStyleClass().add("live-metrics");liveMetrics.setWrapText(true);
        liveSpinner=new ProgressIndicator();liveSpinner.setPrefSize(18,18);liveSpinner.setMaxSize(18,18);
        batchCount=new TextField("5");batchCount.setPrefColumnCount(4);batchCount.setTooltip(new Tooltip("Number of Wander attempts; rejected questions count as attempts. Pause at any time."));batchCount.setOnAction(ev->startConfiguredBatch());exploreOne=button("Once",()->startExplore(1));exploreBatch=button("Explore",this::startConfiguredBatch);exploreBatch.getStyleClass().add("primary-action");
        explorePause=button("Pause",()->e.pause());fastMode=new CheckBox("Fast Wander");fastMode.setSelected(e.fast());
        fastMode.setTooltip(new Tooltip(SettingsPane.FAST_HELP));
        fastMode.setOnAction(ev->{if(e.busy){fastMode.setSelected(e.fast());return;}try{var cfg=Json.copy(e.config);cfg.put("fast_wander",fastMode.isSelected());Json.write(Path.of("app.json"),cfg);synchronized(e){e.config.put("fast_wander",fastMode.isSelected());}}catch(IOException ex){fastMode.setSelected(e.fast());error(ex);}});
        shortRatio=new Slider(0,100,e.shortPercent());shortRatio.setPrefWidth(200);shortRatio.setBlockIncrement(5);shortRatio.setMajorTickUnit(25);shortRatio.setMinorTickCount(4);shortRatio.setSnapToTicks(true);mixLabel=new Label();shortRatio.valueProperty().addListener((o,a,b)->updateMixLabel());updateMixLabel();shortenLong=new CheckBox("Shorten overlong short questions (extra API call)");shortenLong.setSelected(e.shortenQuestions());
        MenuButton prompts=new MenuButton("Prompts");for(String name:List.of("wander","short-question","long-question","discovery","search","novelty","shorten","response","wander-finish","discovery-format","ant-remodel")){MenuItem item=new MenuItem(name.replace('-',' '));item.setOnAction(ev->open("Prompts/"+name+".md"));prompts.getItems().add(item);}
        VBox options=new VBox(8,new FlowPane(12,8,SettingsPane.help(fastMode,SettingsPane.FAST_HELP),mixLabel,SettingsPane.help(shortRatio,"Choose the percentage of generated listening questions intended to be short rather than long."),SettingsPane.help(shortenLong,"If enabled, request another paid model completion to shorten an overlong short question.")),new FlowPane(8,8,prompts,button("Model…",this::configureLive),button("Copy bug report",this::copyBugReport)),liveMetrics);options.getStyleClass().add("wander-options-content");
        TitledPane settings=new TitledPane("Exploration options & diagnostics",options);settings.setExpanded(false);settings.setAnimated(false);settings.getStyleClass().add("wander-options");
        HBox controls=new HBox(8,liveSpinner,liveTitle,new Label("Attempts"),batchCount,exploreBatch,exploreOne,explorePause);controls.setAlignment(javafx.geometry.Pos.CENTER_LEFT);controls.getStyleClass().add("wander-toolbar");
        FlowPane directed=new FlowPane(8,5,button("Directed investigation…",()->openInvestigation(InvestigationPlan.Mode.DIRECTED_WANDER,"","")),button("Explore open tabs…",()->openInvestigation(InvestigationPlan.Mode.OPEN_TABS,"","")));
        VBox top=new VBox(3,controls,directed,settings);top.getStyleClass().add("wander-top");
        liveTrail=new ListView<>();liveTrail.getStyleClass().add("wander-trail");liveTrail.setPlaceholder(new Label("Explore to begin a new trail."));
        liveTrail.setCellFactory(list->new ListCell<Engine.Trace>(){@Override protected void updateItem(Engine.Trace t,boolean empty){super.updateItem(t,empty);setText(null);setGraphic(null);setTooltip(null);if(empty||t==null)return;Label tag=new Label(traceKind(t.kind())+"  ·  "+t.time().substring(11,19));tag.getStyleClass().add("trace-tag");if(t.kind().equals("accepted"))tag.getStyleClass().add("trace-accepted");if(t.kind().equals("error")||t.kind().equals("rejected"))tag.getStyleClass().add("trace-error");Label title=new Label(compactTrace(t.title()));title.getStyleClass().add("wander-event-title");title.setWrapText(true);title.maxWidthProperty().bind(widthProperty().subtract(30));setGraphic(new VBox(3,tag,title));setTooltip(new Tooltip(t.title()));}});
        traceTitle=new Label("Select an event to inspect it");traceTitle.getStyleClass().add("wander-detail-title");traceTitle.setWrapText(true);
        traceDetail=new NotePane("Wander.md",this::followTraceLink,()->{},()->{},text->{},selectionResults);traceDetail.setTop(null);
        liveTrail.getSelectionModel().selectedItemProperty().addListener((o,old,t)->{if(t!=null&&!Objects.equals(t,displayedTrace)){displayedTrace=t;traceTitle.setText(compactTrace(t.title()));traceTitle.setTooltip(new Tooltip(t.title()));renderTrace(t);}});
        followLive=new CheckBox("Follow live");followLive.setSelected(true);technicalEvents=new CheckBox("Technical events");technicalEvents.setTooltip(new Tooltip("Include API requests, responses, local operations and audio activity."));technicalEvents.setOnAction(ev->{lastTrace=-1;refreshLive();});followLive.setOnAction(ev->{if(followLive.isSelected()){lastTrace=-1;refreshLive();}});liveTrail.setOnMousePressed(ev->{if(ev.getTarget() instanceof Node node){for(Node n=node;n!=null;n=n.getParent())if(n instanceof ListCell<?>){followLive.setSelected(false);break;}}});
        Label trailLabel=new Label("Exploration trail");trailLabel.getStyleClass().add("wander-section-title");VBox left=new VBox(8,trailLabel,new FlowPane(12,6,followLive,technicalEvents),liveTrail);left.getStyleClass().add("wander-sidebar");left.setMinWidth(160);VBox.setVgrow(liveTrail,Priority.ALWAYS);
        latestKind=new Label("LATEST DISCOVERY");latestKind.getStyleClass().add("wander-eyebrow");latestQuestion=new Label("No question discovered yet");latestQuestion.setWrapText(true);latestQuestion.setMaxWidth(Double.MAX_VALUE);latestQuestion.getStyleClass().add("question-preview");latestQuestion.setMaxHeight(124);
        Button browse=button("Questions ›",()->showPage("Questions"));browse.getStyleClass().add("quiet-button");Region gap=new Region();HBox.setHgrow(gap,Priority.ALWAYS);HBox questionHead=new HBox(8,latestKind,gap,browse);questionHead.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        VBox questionCard=new VBox(6,questionHead,latestQuestion);questionCard.getStyleClass().add("wander-discovery");
        VBox inspect=new VBox(10,questionCard,new Separator(),traceTitle,traceDetail);inspect.getStyleClass().add("wander-inspector");VBox.setVgrow(traceDetail,Priority.ALWAYS);
        SplitPane split=new SplitPane(left,inspect);split.setDividerPositions(.30);BorderPane pane=new BorderPane(split);pane.setTop(top);return pane;
    }
    static String traceKind(String kind){return switch(kind){case "note"->"Read";case "search"->"Search";case "decision"->"Decision";case "candidate"->"Question";case "accepted"->"Discovery";case "rejected"->"Repeated";case "summary"->"Wander";case "error"->"Error";default->kind;};}
    static boolean narrativeTrace(Engine.Trace t){return Set.of("note","search","decision","candidate","accepted","rejected","error","summary").contains(t.kind());}
    static String compactTrace(String value){return value.replaceAll("(?i)Conversations/ChatGPT/","").replaceAll("(?i)--[0-9a-f]{24,}(?=\\.md)","").replaceAll("(?i)Discoveries/([0-9a-f]{8})-[0-9a-f-]{27}\\.md","Discovery $1").replaceAll("(?i) - [0-9a-f]{8}-[0-9a-f-]{27}(?=\\.md)","").replaceAll("(?i)\\.md(?=\\s|$)","");}
    void inspectSelectedQuestion(){var selected=catalog.getSelectionModel().getSelectedItem();showPage("Questions");if(selected!=null)questionList.getItems().stream().filter(x->x.id().equals(selected.id())).findFirst().ifPresent(x->questionList.getSelectionModel().select(x));}
    Node questions(){
        questionText=new TextArea();questionText.setWrapText(true);questionText.setPromptText("Select a question to read or edit its full text.");questionText.setDisable(true);questionText.getStyleClass().addAll("editor","question-edit");questionText.setPrefRowCount(3);questionText.setMinHeight(78);questionText.setMaxHeight(128);
        questionInfo=new Label("Select a question");questionInfo.setWrapText(true);
        saveQuestion=button("Save question",this::saveQuestionEdit);previewQuestion=button("Play audio",this::previewSelected);sourceQuestion=button("Open discovery note",this::openQuestionSource);saveQuestion.setDisable(true);previewQuestion.setDisable(true);sourceQuestion.setDisable(true);
        toggleQuestion=button("Disable in field",()->changeQuestionAvailability(false));deleteQuestion=button("Delete question",()->changeQuestionAvailability(true));toggleQuestion.setDisable(true);deleteQuestion.setDisable(true);
        questionText.textProperty().addListener((o,a,b)->{if(!updatingQuestion){var selected=questionList.getSelectionModel().getSelectedItem();questionDirty=selected!=null&&!selected.question().equals(b);saveQuestion.setDisable(!questionDirty);previewQuestion.setDisable(questionDirty||selected==null||!selected.ready());}});
        questionList.getSelectionModel().selectedItemProperty().addListener((o,a,b)->{if(updatingQuestion)return;if(questionDirty&&a!=null&&!Objects.equals(a,b)){if(!accept("Discard unsaved question changes?","Save the question first if you want to keep these edits.")){updatingQuestion=true;questionList.getSelectionModel().select(a);updatingQuestion=false;return;}}displayQuestion(b);});
        Button stopPreview=button("Stop preview",preview::stop);VBox actions=new VBox(6,saveQuestion,previewQuestion,stopPreview,sourceQuestion,new Separator(),toggleQuestion,deleteQuestion);for(Button action:List.of(saveQuestion,previewQuestion,stopPreview,sourceQuestion,toggleQuestion,deleteQuestion)){action.setMaxWidth(Double.MAX_VALUE);action.setAlignment(javafx.geometry.Pos.CENTER_LEFT);}deleteQuestion.getStyleClass().add("question-delete");VBox detail=new VBox(12,questionInfo,questionText,actions);detail.getStyleClass().add("question-detail");
        ScrollPane inspector=new ScrollPane(detail);inspector.setFitToWidth(true);inspector.setMinWidth(220);inspector.getStyleClass().add("question-inspector");questionList.getStyleClass().add("question-list");var split=new SplitPane(section("Questions · ● audio ready",questionList),inspector);split.setDividerPositions(.65);return split;
    }
    void displayQuestion(QuestionRow row){boolean prior=updatingQuestion;updatingQuestion=true;try{questionDirty=false;questionText.setDisable(row==null);questionText.setText(row==null?"":row.question());questionInfo.setText(row==null?"Select a question":(row.enabled()?"Enabled in field":"Disabled in field")+" · "+(row.ready()?"Audio ready":"Audio pending")+" · "+Engine.wordCount(row.question())+" words"+(row.note().isBlank()?" · Imported question":""));questionInfo.setTooltip(row==null||row.note().isBlank()?null:new Tooltip(row.note()));saveQuestion.setDisable(true);previewQuestion.setDisable(row==null||!row.ready());sourceQuestion.setDisable(row==null||row.note().isBlank());toggleQuestion.setDisable(row==null);deleteQuestion.setDisable(row==null);toggleQuestion.setText(row!=null&&!row.enabled()?"Enable in field":"Disable in field");}finally{updatingQuestion=prior;}}
    void changeQuestionAvailability(boolean delete){var row=questionList.getSelectionModel().getSelectedItem();if(row==null||questionSaving)return;if(questionDirty){error(new IOException("Save or discard your question edits first."));return;}if(e.busy){error(new IOException("Pause Wander before changing the catalog."));return;}
        if(delete&&!accept("Delete this question?","The question will be removed from the catalog and listening field. Its discovery note and cached audio will remain."))return;
        Engine captured=e;questionSaving=true;questionList.setDisable(true);questionText.setDisable(true);toggleQuestion.setDisable(true);deleteQuestion.setDisable(true);if(delete)preview.stop();
        Thread.startVirtualThread(()->{try{if(delete)captured.deleteQuestion(row.id());else captured.setQuestionEnabled(row.id(),!row.enabled());Platform.runLater(()->{if(e!=captured)return;questionSaving=false;questionList.setDisable(false);if(delete){questionList.getSelectionModel().clearSelection();displayQuestion(null);}else displayQuestion(new QuestionRow(row.id(),row.question(),row.note(),row.ready(),!row.enabled()));refresh();});}catch(Exception ex){Platform.runLater(()->{if(e!=captured)return;questionSaving=false;questionList.setDisable(false);displayQuestion(row);error(ex);});}});
    }
    void saveQuestionEdit(){var row=questionList.getSelectionModel().getSelectedItem();if(row==null||!questionDirty||questionSaving)return;if(e.busy){error(new IOException("Pause Wander before editing a question."));return;}var matching=editors.values().stream().filter(x->x.id().equals(row.note())).toList();var ed=matching.stream().findFirst().orElse(null);if(matching.stream().anyMatch(x->x.pane().saving()||!x.pane().loaded()||x.dirty())){error(new IOException("Save or close the unsaved discovery note before editing its question."));return;}
        String text=questionText.getText();Engine captured=e;questionSaving=true;saveQuestion.setDisable(true);questionText.setDisable(true);questionList.setDisable(true);Thread.startVirtualThread(()->{try{captured.editQuestion(row.id(),row.question(),text);String updated=ed==null?null:captured.v.read(row.note());Platform.runLater(()->{if(e!=captured)return;for(var other:matching)if(editors.get(other.view().uid)==other&&!other.dirty()){other.original()[0]=updated;other.pane().setText(updated);}questionSaving=false;questionDirty=false;questionText.setDisable(false);questionList.setDisable(false);displayQuestion(new QuestionRow(row.id(),text.strip(),row.note(),false,row.enabled()));refresh();});}catch(Exception ex){Platform.runLater(()->{if(e!=captured)return;questionSaving=false;questionList.setDisable(false);questionText.setDisable(false);saveQuestion.setDisable(false);error(ex);});}});
    }
    void previewSelected(){var row=questionList.getSelectionModel().getSelectedItem();if(row==null||questionDirty)return;Path wav=e.wav(row.question());preview.play(wav,ex->Platform.runLater(()->error(ex)));}
    void openQuestionSource(){var row=questionList.getSelectionModel().getSelectedItem();if(row==null||row.note().isBlank())return;open(row.note());}
    void updateTree(List<String> paths){var expanded=new HashSet<String>();var prior=notes.getSelectionModel().getSelectedItem();String selection=prior==null?"":prior.getValue().path();collectExpanded(notes.getRoot(),expanded);var index=new HashMap<String,TreeItem<VaultTree.Entry>>();var item=treeItem(VaultTree.build(paths),expanded,index);item.setExpanded(true);notes.setRoot(item);if(index.containsKey(selection))notes.getSelectionModel().select(index.get(selection));}
    void collectExpanded(TreeItem<VaultTree.Entry> item,Set<String> paths){if(item==null)return;if(item.isExpanded())paths.add(item.getValue().path());for(var child:item.getChildren())collectExpanded(child,paths);}
    TreeItem<VaultTree.Entry> treeItem(VaultTree.Entry entry,Set<String> expanded,Map<String,TreeItem<VaultTree.Entry>> index){var item=new TreeItem<>(entry);index.put(entry.path(),item);for(var child:entry.children())item.getChildren().add(treeItem(child,expanded,index));item.setExpanded(expanded.contains(entry.path()));return item;}
    void copyBugReport(){Engine captured=e;Thread.startVirtualThread(()->{try{String report=captured.lastBugReport.isBlank()?captured.diagnostics.safeReport():captured.lastBugReport;Platform.runLater(()->{var content=new javafx.scene.input.ClipboardContent();content.putString(report);boolean copied=javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);new Alert(copied?Alert.AlertType.INFORMATION:Alert.AlertType.ERROR,copied?"Bug report copied. Paste it into your support chat. Private note excerpts and raw model replies are excluded.":"Clipboard unavailable. Use Settings to export the diagnostic log.",ButtonType.OK).show();});}catch(IOException ex){Platform.runLater(()->error(ex));}});}
    void renderTrace(Engine.Trace trace){NotePane pane=traceDetail;String text=formatTrace(trace);var paths=lastNotes;var titles=lastTitles;String from="Wander.md";for(String path:paths)if(trace.title().contains(path)||trace.detail().startsWith(path+"\n")){from=path;break;}String source=from;Thread.startVirtualThread(()->{var doc=MarkdownNote.withLinkTitles(MarkdownNote.parse(text,"Exploration"),source,paths,titles);Platform.runLater(()->{if(!closing&&traceDetail==pane&&Objects.equals(displayedTrace,trace)){pane.load(text,doc);if(!doc.blocks().isEmpty())pane.reader.scrollTo(0);}});});}
    void followTraceLink(String target,boolean background){var t=displayedTrace;String from="Wander.md";if(t!=null){for(String path:lastNotes)if(t.title().contains(path)||t.detail().startsWith(path+"\n")){from=path;break;}}followLink(null,from,target,background);}
    String formatTrace(Engine.Trace t){if(!t.kind().equals("result"))return t.detail();try{var data=map(parse(t.detail()));var lines=new StringBuilder();for(var x:data.entrySet())lines.append("## ").append(x.getKey().replace('_',' ')).append("\n\n").append(x.getValue()).append("\n\n");return lines.toString();}catch(Exception ex){return t.detail();}}
    void startConfiguredBatch(){try{int count=RouterReply.parseBudget(batchCount.getText());batchCount.setText(RouterReply.formatCount(count));startExplore(count);}catch(IllegalArgumentException ex){error(new IOException("Enter a positive whole number of Wander attempts."));}}
    void updateMixLabel(){int p=(int)Math.round(shortRatio.getValue());mixLabel.setText("Short "+p+"% / Long "+(100-p)+"%");}
    void startExplore(int count){if(importing||closing||e.busy||questionSaving)return;showPage("Wander");try{var cfg=Json.copy(e.config);cfg.put("short_question_percent",(int)Math.round(shortRatio.getValue()));cfg.put("shorten_overlong_questions",shortenLong.isSelected());Json.write(Path.of("app.json"),cfg);synchronized(e){e.config.putAll(cfg);}}catch(IOException ex){error(ex);return;}if(!b(e.config,"mock")&&(e.apiKey().isBlank()||s(e.config,"model").isBlank())){configureLive();status.setText("Wander needs an OpenRouter API key. Local features are available without it.");return;}e.startBatch(true,count);refreshLive();}
    void refreshLive(){if(closing||importing||liveTrail==null)return;var a=e.activity;boolean running=e.busy;double elapsed=(System.nanoTime()-a.sinceNanos())/1e9;
        String brief=running?compactTrace(a.title())+"  ·  "+e.batchAttempt+"/"+e.batchTarget+"  ·  "+e.accepted+" accepted":compactTrace(a.title());if(!Objects.equals(liveTitle.getText(),brief)){liveTitle.setText(brief);liveTitle.setTooltip(new Tooltip(a.title()));}
        liveSpinner.setVisible(running);liveSpinner.setManaged(running);
        liveMetrics.setText((b(e.config,"mock")?"TEST FIXTURE · ":"LIVE · ")+(running?String.format(Locale.ROOT,"%.1fs in current step  ·  ",elapsed):"")+"Attempt "+e.batchAttempt+" / "+e.batchTarget+"  ·  "+e.accepted+" accepted  ·  "+e.modelRequests+" API calls  ·  "+String.format(Locale.ROOT,"%.1fs model time",e.modelMillis/1000.0)+"  ·  "+RouterReply.formatCount(e.inputTokens)+" in / "+RouterReply.formatCount(e.outputTokens)+" out tokens  ·  "+e.speechPending.size()+" speech queued  ·  "+e.speechStatus+"\n"+e.chainNotes.status);
        shortRatio.setDisable(running);shortenLong.setDisable(running);batchCount.setDisable(running);exploreOne.setDisable(running);exploreBatch.setDisable(running);explorePause.setDisable(!running);fastMode.setDisable(running);
        var all=e.traces();if(all.isEmpty()||all.getLast().seq()==lastTrace)return;lastTrace=all.getLast().seq();var visible=technicalEvents.isSelected()?all:all.stream().filter(FxApp::narrativeTrace).toList();var old=liveTrail.getSelectionModel().getSelectedItem();if(!visible.equals(liveTrail.getItems())){liveTrail.getItems().setAll(visible);if(old!=null&&visible.contains(old))liveTrail.getSelectionModel().select(old);}
        if(followLive.isSelected()&&!visible.isEmpty()){Engine.Trace next=visible.getLast();liveTrail.getSelectionModel().select(next);liveTrail.scrollTo(visible.size()-1);}
        for(int i=all.size()-1;i>=0;i--){var t=all.get(i);if(t.kind().equals("accepted")){latestKind.setText("LATEST DISCOVERY");latestQuestion.setText(t.title().replaceFirst("^Accepted · ",""));break;}if(t.kind().equals("rejected")){latestKind.setText("REPEATED QUESTION");latestQuestion.setText(t.detail().split("\\n",2)[0]);break;}if(t.kind().equals("candidate")&&t.title().equals("Proposed question")){latestKind.setText("PROPOSED QUESTION");latestQuestion.setText(t.detail().split("\\n",2)[0]);break;}}
    }

    Node home(){
        Label headline=new Label("A place for your thoughts to wander");headline.getStyleClass().add("home-title");
        Label description=new Label("Start anywhere. Read, write, listen or follow something interesting. Your library can grow from a single thought.");description.setWrapText(true);
        homeStatus=new Label("Reading your vault…");homeStatus.setWrapText(true);homeMode=new Label();homeMode.setWrapText(true);
        homeExplore=button("Configure exploration batch",this::exploreFromHome);homeExplore.getStyleClass().add("primary-action");homeExplore.setDisable(true);
        homePause=button("Pause exploration",()->e.pause());homePause.setDisable(true);
        homeListen=button("Enter listening field",()->showPage("Listen"));homeListen.setDisable(false);
        VBox add=new VBox(10,new Label("Your library"),new Label("Open an existing vault or add a copy of your notes and conversations."),bar(button("Open vault…",this::openVault),button("Import vault…",this::copyVault),button("Import ChatGPT export…",this::importChatGPT)),button("Import existing question catalog…",this::importCatalog));
        VBox generate=new VBox(10,new Label("Let Chatterbox explore"),homeMode,bar(homeExplore,homePause),new FlowPane(8,6,button("Configure live exploration…",this::configureLive),button("Unattended intelligence…",()->showPage("Unattended"))),homeStatus);
        VBox experience=new VBox(10,new Label("Listen to the questions"),new Label("Generated questions appear in the listening field after speech is rendered."),bar(homeListen,button("Render missing speech",()->e.renderAll())));
        for(VBox card:List.of(add,generate,experience))card.getStyleClass().add("home-card");
        VBox internet=new VBox(10,new Label("Explore the world"),new Label("Discover a random Wikipedia article and follow its links into your own growing library."),bar(button("Random Wikipedia article",this::randomWikipedia),button("Open article…",this::chooseWikipedia)));internet.getStyleClass().add("home-card");
        homeReadiness=new Label("Checking local readiness…");homeReadiness.setWrapText(true);
        VBox beginning=new VBox(10,new Label("Begin without an archive"),new Label("Install a small linked library with five authored listening questions, or start with your own note. No model account needed."),new FlowPane(8,6,button("Install starter library…",this::installStarterLibrary),button("Write a note…",this::newNote),button("Open Chat",()->newChat(null,false))));
        beginning.getStyleClass().add("home-card");
        VBox setup=new VBox(10,new Label("Optional setup"),homeReadiness,new FlowPane(8,6,button("Set up local voice",this::configureSpeech),button("Set up a model",this::configureModel)));
        setup.getStyleClass().add("home-card");
        VBox content=new VBox(18,headline,description,beginning,internet,setup,experience,generate,add);content.setPadding(new Insets(26));content.setMaxWidth(900);
        ScrollPane scroll=new ScrollPane(content);scroll.setFitToWidth(true);return scroll;
    }
    void configureLive(){showPage("Settings");}
    void configureSpeech(){showPage("Settings");settingsPane.focusSpeech();}
    void configureModel(){showPage("Settings");settingsPane.focusModel();}
    void installStarterLibrary(){
        if(!readyToImport())return;
        var destination=importDestination("Install starter library",StarterLibrary.DEFAULT_FOLDER,true);
        if(destination.isEmpty())return;
        Engine captured=e;importing=true;root.setDisable(true);status.setText("Adding starter notes and questions…");
        Thread.startVirtualThread(()->{
            try{
                var result=StarterLibrary.install(captured,destination.get());
                Platform.runLater(()->{
                    if(e!=captured||closing)return;
                    importing=false;root.setDisable(false);
                    captured.status="Starter library: "+result.created()+" notes added · "+result.preserved()+" existing files preserved · "+result.questions()+" questions added";
                    refresh();open(result.welcome());
                    if(!b(captured.config,"mock"))Thread.startVirtualThread(captured::renderAll);
                    else status.setText("Starter library installed. Fixture mode uses silent test audio.");
                });
            }catch(Exception ex){Platform.runLater(()->{if(e==captured&&!closing){importing=false;root.setDisable(false);refresh();error(ex);}});}
        });
    }
    void exploreFromHome(){showPage("Wander");batchCount.requestFocus();}
    String noteDisplayName(String id){return lastTitles.getOrDefault(id,MarkdownNote.displayName(id));}
    record RefreshData(List<String> notes,List<QuestionRow> catalog,Map<String,Object> job,int audioReady,Map<String,String> titles,UnattendedWork.Activity activity){}
    void refresh(){
        if(closing||importing||refreshPending)return;refreshPending=true;Engine captured=e;Vault source=v;
        Thread.startVirtualThread(()->{try{
            source.refreshIndexIfNeeded();var n=source.notes(true);var questions=captured.catalog();var c=new ArrayList<QuestionRow>();int ready=0;
            for(var q:questions){boolean exists=Files.isRegularFile(captured.wav(s(q,"question")));if(exists)ready++;c.add(new QuestionRow(s(q,"id"),s(q,"question"),s(q,"note"),exists,Engine.questionEnabled(q)));}
            var data=new RefreshData(n,c,captured.jobSnapshot(),ready,source.legacyTitles(),collectActivity(source,n));Platform.runLater(()->{if(e!=captured)return;refreshPending=false;if(!closing&&!importing)applyRefresh(data);});
        }catch(Exception ex){Platform.runLater(()->{if(e==captured){refreshPending=false;if(!closing&&!importing)status.setText(ex.getMessage());}});}});
    }
    void applyRefresh(RefreshData data){
        activitySources=data.activity();
        if(workspace.isShowing("Settings"))settingsPane.refreshStats();
        var n=data.notes();var c=data.catalog();if(!n.equals(lastNotes)||!data.titles().equals(lastTitles)){refreshing=true;try{lastNotes=n;lastTitles=data.titles();selectionResults.titles=lastTitles;selectionResults.paths=lastNotes;updateTree(n);hits.refresh();}finally{refreshing=false;}}
        if(!c.equals(lastCatalog)){lastCatalog=c;var old=questionList.getSelectionModel().getSelectedItem();var oldWander=catalog.getSelectionModel().getSelectedItem();updatingQuestion=true;try{catalog.getItems().setAll(c);questionList.getItems().setAll(c);if(oldWander!=null)c.stream().filter(x->x.id().equals(oldWander.id())).findFirst().ifPresent(catalog.getSelectionModel()::select);var next=old==null?null:c.stream().filter(x->x.id().equals(old.id())).findFirst().orElse(null);if(next!=null)questionList.getSelectionModel().select(next);if(!questionDirty&&!questionSaving)displayQuestion(next);}finally{updatingQuestion=false;}}
        job.setText(e.busy?"Running":"Idle / paused");long sources=n.stream().filter(x->!x.startsWith("Prompts/")).count();
        homeMode.setText(b(e.config,"mock")?"Demo mode: fixed discoveries and silent test audio. Configure live exploration to use your actual notes.":(e.apiKey().isBlank()||s(e.config,"model").isBlank()?"Connect to OpenRouter to begin live exploration.":"Live exploration · "+s(e.config,"model")));
        homeStatus.setText(sources+" notes · "+c.size()+" questions · "+data.audioReady()+" ready to hear\n"+e.status);
        homeExplore.setDisable(sources==0||e.busy);homePause.setDisable(!e.busy);homeListen.setDisable(false);
        homeReadiness.setText((b(e.config,"mock")?"Fixture mode: silent test speech":data.audioReady()>0?data.audioReady()+" speech recordings ready": "Local speech: configure or render a voice")+"\n"+(!b(e.config,"mock")&&!e.apiKey().isBlank()&&!s(e.config,"model").isBlank()?"Model selected and key available (verify in Settings)":"Model not configured; reading and local exploration are still available."));
        for(var pane:listeningFields.values())pane.updateAvailability(c.size(),(int)c.stream().filter(q->q.enabled()&&q.ready()).count());
        status.setText(e.status+"   ·   "+sources+" notes   ·   "+c.size()+" questions");if(firstRefresh){firstRefresh=false;if(b(e.config,"bundled_audio")&&!c.isEmpty()&&workspace.isSelected("Start"))showPage("Listen");}
    }
    void rebuildIndex(){runMaintenance("Rebuilding search index",(cancel,progress)->v.reindex(),false);}
    void exportConcordance(){runMaintenance("Exporting concordance",(cancel,progress)->v.concordance(cancel::get,progress),true);}
    interface Maintenance {void run(java.util.concurrent.atomic.AtomicBoolean cancel,java.util.function.Consumer<String> progress)throws Exception;}
    void runMaintenance(String title,Maintenance operation,boolean cancellable){
        if(!readyToImport())return;importing=true;var cancel=new java.util.concurrent.atomic.AtomicBoolean();
        Stage dialog=new Stage();dialog.initOwner(stage);dialog.initModality(javafx.stage.Modality.WINDOW_MODAL);dialog.setTitle(title);
        Label detail=new Label(title+"…");detail.setWrapText(true);ProgressBar progress=new ProgressBar(-1);progress.setMaxWidth(Double.MAX_VALUE);
        Button stop=button("Cancel",()->{cancel.set(true);detail.setText("Cancelling after the current step…");});stop.setDisable(!cancellable);
        VBox content=new VBox(14,detail,progress,stop);content.setPadding(new Insets(22));dialog.setScene(new Scene(content,460,150));dialog.setOnCloseRequest(ev->{ev.consume();if(cancellable)cancel.set(true);});dialog.show();
        Thread.startVirtualThread(()->{String result;try{operation.run(cancel,msg->Platform.runLater(()->{if(!cancel.get())detail.setText(msg);}));result=cancellable?"Concordance saved: "+v.index.resolve("concordance.md"):"Search index rebuilt";}catch(java.io.InterruptedIOException ex){result="Export cancelled; previous concordance retained";}catch(Exception ex){result="Operation failed: "+ex.getMessage();}final String message=result;Platform.runLater(()->{dialog.hide();importing=false;e.status=message;status.setText(message);refresh();});});
    }
    void search(){String q=query.getText();Engine captured=e;async(()->{long began=System.nanoTime();var matches=captured.v.search(q,100);captured.diagnostics.write("search_timing","elapsed_ms",Engine.ms(began),"hits",matches.size());Platform.runLater(()->{if(e==captured&&q.equals(query.getText()))hits.setItems(FXCollections.observableArrayList(matches));});});}
    record Destination(String id,String anchor){}
    void recordVisit(String path){if(records!=null&&!closing&&!importing)records.visit(path);}
    List<ExplorationRecords.OpenDocument> openDocumentTabs(){return editors.values().stream().map(ed->new ExplorationRecords.OpenDocument(ed.view().uid,ed.id())).toList();}
    static boolean validDocumentKey(String key){
        if(key==null||!key.startsWith("note:"))return false;
        String[] parts=key.split(":",3);
        if(parts.length!=3||parts[2].isBlank())return false;
        try{UUID.fromString(parts[1]);Path p=Path.of(parts[2]);return !p.isAbsolute()&&!p.normalize().startsWith("..")&&parts[2].toLowerCase(Locale.ROOT).endsWith(".md");}
        catch(RuntimeException ex){return false;}
    }
    final class DocumentView extends BorderPane {
        final String uid;
        final DocumentSpeech speech=new DocumentSpeech();
        final Button readAloud=button("Read aloud",this::toggleSpeech),discuss=button("Discuss in Chat",this::discuss),discover=button("Discover",this::discover);
        final Label speechStatus=new Label();
        final ArrayList<Destination> trail=new ArrayList<>();
        final Button back=button("←",()->history(-1)),forward=button("→",()->history(1));
        int cursor=0;
        long navigation,speechRequest;
        DocumentView(String uid,String id,String anchor){
            this.uid=uid;trail.add(new Destination(id,anchor));setTop(new FlowPane(8,5,back,forward,readAloud,discuss,discover,speechStatus));speechStatus.setWrapText(true);
            discuss.setTooltip(new Tooltip("Start a conversation about this note with its linked source context. Uses your configured model and may incur a charge."));
            back.setTooltip(new Tooltip("Back (Ctrl+Left)"));forward.setTooltip(new Tooltip("Forward (Ctrl+Right)"));
            loadDocument(this,id,anchor);updateHistory();
        }
        void discover(){Editor ed=editors.get(uid);if(ed!=null)newDiscovery(ed.id(),"");}
        void discuss(){
            Editor ed=editors.get(uid);if(ed==null||!ed.pane().loaded())return;
            String selected=ed.pane().selectedText();
            discussNote(new DiscussionContext.Source(ed.id(),ed.pane().text(),selected));
        }
        void toggleSpeech(){
            if(speech.running()){speechRequest++;speech.stop();readAloud.setText("Read aloud");speechStatus.setText("");return;}
            Editor ed=editors.get(uid);if(ed==null||!ed.pane().loaded())return;
            String snapshot=ed.pane().text();
            var parsed=MarkdownNote.parse(snapshot,ed.pane().title());
            String readable=parsed.blocks().stream().map(ReadingSelection::visible).collect(java.util.stream.Collectors.joining("\n\n"));
            long token=++speechRequest;readAloud.setText("Stop reading");speechStatus.setText("Preparing speech…");
            speech.start(e.speechConfig(),readable,message->Platform.runLater(()->{
                if(editors.get(uid)!=ed||speechRequest!=token)return;
                speechStatus.setText(message);
                if(message.equals("Finished reading")||message.equals("No readable text")||message.startsWith("Read aloud:"))readAloud.setText("Read aloud");
            }));
        }
        String key(){return "note:"+uid+":"+trail.get(cursor).id();}
        void updateHistory(){back.setDisable(cursor<=0);forward.setDisable(cursor>=trail.size()-1);}
        void navigate(Destination destination){
            Editor ed=editors.get(uid);if(ed==null)return;
            if(trail.get(cursor).equals(destination)){ed.pane().goTo(destination.anchor());recordVisit(destination.id());return;}
            if(!confirm(ed))return;
            while(trail.size()>cursor+1)trail.removeLast();
            trail.add(destination);cursor++;loadDocument(this,destination.id(),destination.anchor());updateHistory();recordVisit(destination.id());
        }
        void history(int step){
            int next=cursor+step;Editor ed=editors.get(uid);
            if(next<0||next>=trail.size()||ed==null||!confirm(ed))return;
            cursor=next;Destination destination=trail.get(cursor);loadDocument(this,destination.id(),destination.anchor());updateHistory();recordVisit(destination.id());
        }
    }
    void navigateHistory(int step){if(workspace.selectedContent() instanceof DocumentView view)view.history(step);}
    void openHit(Vault.Hit hit){if(hit==null)return;var ed=openDocument(hit.path(),"",null,false);if(ed!=null)ed.pane().goToHit(hit);}
    void open(String id){open(id,"");}
    void open(String id,String anchor){openDocument(id,anchor,null,false);}
    Editor openDocument(String id,String anchor,Tab origin,boolean background){return openDocument(id,anchor,origin,background,false,false);}
    Editor openDocument(String id,String anchor,Tab origin,boolean background,boolean forceNew,boolean replaceOrigin){
        if(origin!=null&&origin.getTabPane()==null)return null;
        // Explicit link clicks in a background tab always create an independent view.
        if(!background&&!forceNew&&!replaceOrigin)for(Editor existing:editors.values())if(existing.id().equals(id)&&!existing.pane().loadFailed()){
            Tab tab=workspace.find(existing.view().key());if(tab!=null){workspace.select(tab);existing.pane().goTo(anchor);recordVisit(id);return existing;}
        }
        DocumentView view=new DocumentView(UUID.randomUUID().toString(),id,anchor);
        Tab tab=replaceOrigin&&origin!=null?workspace.replaceTab(origin,view.key(),view):workspace.open(view.key(),view,origin,background);
        if(tab==null){Editor abandoned=editors.remove(view.uid);if(abandoned!=null){abandoned.pane().dispose();view.speech.close();}return null;}
        recordVisit(id);return editors.get(view.uid);
    }
    void loadDocument(DocumentView view,String id,String anchor){
        Editor prior=editors.remove(view.uid);if(prior!=null)prior.pane().dispose();view.speechRequest++;view.speech.stop();view.readAloud.setText("Read aloud");view.speechStatus.setText("");view.navigation++;
        Vault captured=v;var paths=lastNotes;var titles=lastTitles;
        NotePane pane=new NotePane(id,(target,background)->followLink(view,id,target,background),
                ()->{var ed=editors.get(view.uid);if(ed!=null)updateTab(ed);},
                ()->{var ed=editors.get(view.uid);if(ed!=null)saveAsync(ed,false);},
                text->insertLink(text,view,id),selectionResults);
        Editor ed=new Editor(id,pane,view,new String[]{""});editors.put(view.uid,ed);
        view.setCenter(pane);updateTab(ed);pane.goTo(anchor);
        Thread.startVirtualThread(()->{try{
            String original=captured.read(id);var parsed=MarkdownNote.withLinkTitles(MarkdownNote.parse(original,MarkdownNote.displayName(id)),id,paths,titles);
            Platform.runLater(()->{if(v==captured&&editors.get(view.uid)==ed){ed.original()[0]=original;pane.load(original,parsed);}});
        }catch(Exception ex){Platform.runLater(()->{if(v==captured&&editors.get(view.uid)==ed){pane.failed(ex.getMessage());e.diagnostics.exception("open note",ex);}});}});
    }
    void followLink(String from,String target){followLink(null,from,target,false);}
    void followLink(DocumentView source,String from,String target,boolean ctrlDown){
        LinkOpening opening=LinkOpening.choose(e.config,ctrlDown);
        var article=WikipediaLinks.article(target);
        if(article!=null){Tab origin=source==null?workspace.selectedTab():workspace.find(source.key());openWikipedia(article,source,origin,opening);return;}
        if(target.matches("(?i)^https?://.*")){try{getHostServices().showDocument(target);}catch(Exception ex){error(ex);}return;}
        Vault captured=v;List<String> known=lastNotes;
        Tab origin=source==null?workspace.selectedTab():workspace.find(source.key());
        long request=source==null?0:opening!=LinkOpening.CURRENT?source.navigation:++source.navigation;
        Thread.startVirtualThread(()->{try{
            var dest=MarkdownNote.resolve(from,target,known,false);
            if(dest==null||!Files.isRegularFile(captured.path(dest.path())))dest=MarkdownNote.resolve(from,target,captured.notes(true));
            var found=dest!=null&&Files.isRegularFile(captured.path(dest.path()))?dest:null;
            Platform.runLater(()->{
                if(v!=captured||closing||importing||workspace==null)return;
                if(origin!=null&&origin.getTabPane()==null)return;
                if(source!=null&&(!editors.containsKey(source.uid)||(opening==LinkOpening.CURRENT&&source.navigation!=request)))return;
                if(found==null){status.setText("Link not found or ambiguous: "+target);return;}
                openLinkedDocument(source,origin,found.path(),found.anchor(),opening);
            });
        }catch(Exception ex){Platform.runLater(()->{if(v==captured&&!closing){status.setText("Could not resolve link: "+target);e.diagnostics.exception("resolve link",ex);}});}});
    }
    void openLinkedDocument(DocumentView source,Tab origin,String path,String anchor,LinkOpening opening){
        if(opening==LinkOpening.CURRENT&&source!=null){source.navigate(new Destination(path,anchor));return;}
        openDocument(path,anchor,origin,opening.background(),opening!=LinkOpening.CURRENT,opening==LinkOpening.CURRENT);
    }
    private boolean wikipediaReady(){return wikipedia!=null&&workspace!=null&&!closing&&!importing;}
    void chooseWikipedia(){
        if(!wikipediaReady())return;
        var dialog=new TextInputDialog();dialog.initOwner(stage);dialog.setTitle("Open Wikipedia article");dialog.setHeaderText("English Wikipedia title or article URL");
        dialog.showAndWait().map(String::strip).filter(q->!q.isBlank()).ifPresent(q->{
            var article=WikipediaLinks.article(q.matches("(?i)^https?://.*")?q:WikipediaLinks.url(q));
            if(article==null){status.setText("Only English Wikipedia main-namespace article URLs are supported.");return;}
            openWikipedia(article,null,workspace.selectedTab(),LinkOpening.NEW_FOREGROUND);
        });
    }
    void repairWikipedia(){
        if(!wikipediaReady())return;
        var articles=lastNotes.stream().filter(WikipediaLinks::safePath).toList();
        if(articles.isEmpty()){status.setText("No imported Wikipedia articles to repair.");return;}
        var choose=new ChoiceDialog<String>(articles.getFirst(),articles);choose.initOwner(stage);choose.setTitle("Repair Wikipedia article");choose.setHeaderText("Choose an imported article to re-import from its original revision");
        choose.showAndWait().ifPresent(path->{
            if(editors.values().stream().anyMatch(ed->ed.id().equals(path))){status.setText("Save and close all tabs for this article before repairing it.");return;}
            var confirm=new Alert(Alert.AlertType.CONFIRMATION,"Replace this note with cleaned article text from the original Wikipedia revision? Existing local edits and images will not be carried over. The complete previous Markdown will be backed up in .chatterbox/wikipedia-recovery.",ButtonType.OK,ButtonType.CANCEL);
            confirm.initOwner(stage);confirm.setHeaderText("Repair "+MarkdownNote.displayName(path));
            if(confirm.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;
            if(!wikipediaReady()||editors.values().stream().anyMatch(ed->ed.id().equals(path)))return;
            WikipediaService captured=wikipedia;status.setText("Repairing Wikipedia article…");
            captured.repair(path,result->Platform.runLater(()->{if(wikipedia!=captured||!wikipediaReady())return;refresh();status.setText("Article repaired; original backed up in .chatterbox/wikipedia-recovery.");openDocument(result.path(),"",workspace.selectedTab(),false);}),ex->Platform.runLater(()->{if(wikipedia==captured&&wikipediaReady())error(ex);}));
        });
    }
    void randomWikipedia(){
        if(!wikipediaReady())return;
        WikipediaService captured=wikipedia;Tab origin=workspace.selectedTab();status.setText(captured.randomReadyCount()>0?"Opening prepared Wikipedia article…":"Finding a random Wikipedia article…");
        captured.random(result->Platform.runLater(()->{
            if(wikipedia!=captured||!wikipediaReady())return;
            if(origin!=null&&origin.getTabPane()==null)return;
            openDocument(result.path(),result.anchor(),origin,false);refresh();
        }),ex->Platform.runLater(()->{if(wikipedia==captured&&wikipediaReady())error(ex);}));
    }
    void openWikipedia(WikipediaLinks.Article article,DocumentView source,Tab origin,LinkOpening opening){
        if(!wikipediaReady())return;
        WikipediaService captured=wikipedia;
        long request=source==null?0:opening!=LinkOpening.CURRENT?source.navigation:++source.navigation;
        status.setText("Opening Wikipedia · "+article.title()+"…");
        captured.open(article,result->Platform.runLater(()->{
            if(wikipedia!=captured||!wikipediaReady())return;
            if(origin!=null&&origin.getTabPane()==null)return;
            if(source!=null&&(!editors.containsKey(source.uid)||(opening==LinkOpening.CURRENT&&source.navigation!=request)))return;
            openLinkedDocument(source,origin,result.path(),result.anchor(),opening);
            refresh();
        }),ex->Platform.runLater(()->{
            if(wikipedia!=captured||!wikipediaReady()||origin!=null&&origin.getTabPane()==null)return;
            if(source!=null&&(!editors.containsKey(source.uid)||(opening==LinkOpening.CURRENT&&source.navigation!=request)))return;
            var fallback=new ButtonType("Open in browser");Alert dialog=new Alert(Alert.AlertType.WARNING,"Could not open "+article.title()+": "+Objects.toString(ex.getMessage(),"Request failed"),fallback,ButtonType.CLOSE);
            dialog.initOwner(stage);dialog.setHeaderText("Wikipedia article unavailable");
            if(dialog.showAndWait().orElse(ButtonType.CLOSE)==fallback)getHostServices().showDocument(WikipediaLinks.url(article.title())+(article.anchor().isBlank()?"":"#"+WikipediaLinks.encode(article.anchor())));
        }));
    }
    void prefetchWikipedia(){
        if(!wikipediaReady()||!wikipedia.prefetchEnabled()||!stage.isShowing()||stage.isIconified())return;
        var candidates=new LinkedHashSet<String>();
        for(Editor ed:editors.values())if(workspace.isShowing(ed.view().key())){
            candidates.addAll(ed.pane().visibleWikipediaLinks());if(candidates.size()>=8)break;
        }
        if(!candidates.isEmpty())wikipedia.prefetch(candidates);
    }
    void updateTab(Editor ed){
        String title=ed.pane().title()+(ed.dirty()?" •":"");
        ed.view().getProperties().put("workspace.title",title);
        workspace.relabel(ed.view(),ed.view().key(),title);
    }
    void closeEditor(Editor ed){
        Tab tab=workspace.find(ed.view().key());if(tab!=null)workspace.close(tab);
    }
    void insertLink(TextArea text,DocumentView view,String id){Editor source=editors.get(view.uid);var d=new TextInputDialog(text.getSelectedText());d.initOwner(stage);d.setHeaderText("Search for a phrase in the vault");d.showAndWait().filter(q->!q.isBlank()).ifPresent(term->{Vault captured=v;Thread.startVirtualThread(()->{try{var matches=captured.search(term,25);Platform.runLater(()->{if(v!=captured||editors.get(view.uid)!=source||matches.isEmpty())return;var choose=new ChoiceDialog<>(matches.getFirst(),matches);choose.initOwner(stage);choose.setHeaderText("Choose matching note");choose.showAndWait().ifPresent(hit->{if(editors.get(view.uid)==source)text.replaceSelection(Vault.markdownLink(id,hit.path(),term));});});}catch(Exception ex){Platform.runLater(()->error(ex));}});});}
    Editor current(){return workspace!=null&&workspace.selectedContent() instanceof DocumentView view?editors.get(view.uid):null;}
    void saveAsync(Editor ed,boolean closeAfter){if(ed.pane().saving()||!ed.pane().loaded())return;if(!ed.dirty()){if(closeAfter)closeEditor(ed);return;}Engine captured=e;String text=ed.pane().text(),expected=ed.original()[0];ed.pane().setSaving(true);status.setText("Saving "+ed.pane().title()+"…");Thread.startVirtualThread(()->{try{Path recovery=captured.saveHumanNote(ed.id(),text,expected);Platform.runLater(()->{if(e!=captured||editors.get(ed.view().uid)!=ed)return;ed.original()[0]=text;ed.pane().setSaving(false);updateTab(ed);if(closeAfter)closeEditor(ed);status.setText("Saved "+ed.pane().title()+(recovery==null?"":" · displaced revision retained"));refresh();});}catch(Exception ex){Platform.runLater(()->{if(e==captured&&editors.get(ed.view().uid)==ed){ed.pane().setSaving(false);error(ex);}});}});}
    boolean save(Editor ed){try{if(ed.dirty()){Path recovery=e.saveHumanNote(ed.id(),ed.pane().text(),ed.original()[0]);if(recovery!=null)status.setText("Saved; displaced revision retained");ed.original()[0]=ed.pane().text();updateTab(ed);}return true;}catch(Exception ex){error(ex);return false;}}
    void saveCurrent(){var ed=current();if(ed!=null)saveAsync(ed,false);}
    boolean confirm(Editor ed){if(ed.pane().saving()){status.setText("Wait for the note save to finish");return false;}if(!ed.dirty())return true;Alert a=new Alert(Alert.AlertType.CONFIRMATION,"Save changes to "+ed.pane().title()+"?",ButtonType.YES,ButtonType.NO,ButtonType.CANCEL);a.initOwner(stage);var r=a.showAndWait().orElse(ButtonType.CANCEL);return r==ButtonType.NO||(r==ButtonType.YES&&save(ed));}
    void newNote(){var selected=notes.getSelectionModel().getSelectedItem();String prefix="";if(selected!=null){var entry=selected.getValue();if(entry.folder())prefix=entry.path();else if(entry.path().contains("/"))prefix=entry.path().substring(0,entry.path().lastIndexOf('/'));}var d=new TextInputDialog((prefix.isBlank()?"":prefix+"/")+"Untitled.md");d.initOwner(stage);d.setHeaderText("Relative note path");d.showAndWait().filter(n->!n.isBlank()).ifPresent(n->{String name=n.endsWith(".md")?n:n+".md";try{v.create(name,"# "+Path.of(name).getFileName().toString().replaceFirst("\\.md$","")+"\n");open(name);refresh();}catch(Exception ex){error(ex);}});}
    boolean readyToImport(){if(importing||closing||questionSaving)return false;if(unattended!=null&&unattended.running()||e!=null&&e.spatialAnts.busy()){error(new IOException("Wait for the active unattended or ant operation before importing."));return false;}if(e.busy){error(new IOException("Pause the current job and wait for it to finish its current step before importing."));return false;}return true;}
    Path chooseFolder(String title){DirectoryChooser d=new DirectoryChooser();d.setTitle(title);var f=d.showDialog(stage);return f==null?null:f.toPath();}
    boolean accept(String title,String message){Alert a=new Alert(Alert.AlertType.CONFIRMATION,message,ButtonType.OK,ButtonType.CANCEL);a.initOwner(stage);a.setHeaderText(title);return a.showAndWait().orElse(ButtonType.CANCEL)==ButtonType.OK;}
    void openVault(){
        if(!readyToChangeVault())return;Path selected=chooseFolder("Open an existing Markdown / Obsidian vault");if(selected!=null)switchVault(selected,false);
    }
    void switchVault(Path selected,boolean fresh){
        if(!readyToChangeVault())return;
        try{selected=selected.toRealPath();if(!Files.isDirectory(selected))throw new IOException("Choose a folder");if(v!=null&&selected.equals(v.root))return;if(fresh){try(var children=Files.list(selected)){if(children.findAny().isPresent())throw new IOException("Choose a new or empty folder for a new vault.");}}}catch(IOException ex){error(ex);return;}
        if(!fresh&&!accept("Open vault in place?","Chatterbox will index this folder and create its own state and prompts. Wander may add links and discoveries if you start it. Use a backup first. No API job starts automatically."))return;
        if(e!=null&&!confirmVaultExit())return;
        final Path next=selected;final Engine old=e;importing=true;root.setDisable(true);status.setText("Opening vault and building index…");
        Thread.startVirtualThread(()->{Engine candidate=null;try{
            var cfg=Json.copy(old==null?detachedConfig:old.config);cfg.put("vault",next.toString());cfg.put("mock",false);remember(cfg,next);
            candidate=JvmOxygenHost.engine(new Vault(next),cfg);if(old!=null&&!old.sessionKey.isBlank())candidate.sessionKey=old.sessionKey;candidate.diagnostics.secret=candidate.apiKey();Json.write(Path.of("app.json"),cfg);final Engine opened=candidate;
            Platform.runLater(()->{if(old!=null)detachVaultViews();Thread.startVirtualThread(()->{if(old!=null)old.close();Platform.runLater(()->{e=opened;v=opened.v;importing=false;start(stage);});});});
        }catch(Exception ex){if(candidate!=null)candidate.close();Platform.runLater(()->{importing=false;root.setDisable(false);error(ex);});}});
    }
    boolean readyToChangeVault(){return !importing&&!closing&&!questionSaving&&(e==null||readyToImport());}
    boolean confirmVaultExit(){
        if(!chatsIdle())return false;
        if(questionDirty&&!accept("Discard unsaved question changes?","Save your question first to keep the changes."))return false;
        for(var ed:List.copyOf(editors.values()))if(!confirm(ed))return false;
        return true;
    }
    static List<String> remembered(Map<String,Object> config){
        var result=new LinkedHashSet<String>();
        String current=s(config,"vault");if(!current.isBlank())result.add(current);
        if(config.get("recent_vaults") instanceof List<?> items)for(Object item:items)if(item instanceof String p&&!p.isBlank())result.add(p);
        return new ArrayList<>(result);
    }
    static void remember(Map<String,Object> config,Path path){
        Path canonical=path.toAbsolutePath().normalize();var recent=remembered(config);recent.removeIf(p->{try{return Path.of(p).toAbsolutePath().normalize().equals(canonical);}catch(RuntimeException ex){return false;}});recent.add(0,canonical.toString());config.put("recent_vaults",recent);
    }
    void createVault(){
        if(!readyToChangeVault())return;
        Path parent=chooseFolder("Choose a parent folder for the new vault");if(parent==null)return;
        TextInputDialog name=new TextInputDialog("New Vault");name.initOwner(stage);name.setHeaderText("Name of the new vault");
        var answer=name.showAndWait();if(answer.isEmpty())return;
        try{
            String value=answer.get().strip();Path part=Path.of(value);
            if(value.isBlank()||part.isAbsolute()||part.getNameCount()!=1||value.startsWith("."))throw new IOException("Enter a simple folder name");
            Path selected=parent.resolve(part);if(!Files.exists(selected))Files.createDirectory(selected);
            switchVault(selected,true);
        }catch(Exception ex){error(ex);}
    }
    VBox vaultManagerContent(){
        Map<String,Object> cfg=e==null?detachedConfig:e.config;
        ListView<String> recent=new ListView<>(FXCollections.observableArrayList(remembered(cfg)));recent.setPlaceholder(new Label("No remembered vaults"));
        recent.setPrefHeight(240);
        Button select=button("Open selected",()->{String p=recent.getSelectionModel().getSelectedItem();if(p!=null)switchVault(Path.of(p),false);});
        Button forget=button("Forget selected",()->{
            String p=recent.getSelectionModel().getSelectedItem();if(p==null)return;
            if(v!=null&&(p.equals(v.root.toString())||p.equals(s(cfg,"vault")))){error(new IOException("Close the active vault before forgetting it."));return;}
            try{var updated=Json.copy(cfg);var paths=remembered(updated);paths.remove(p);updated.put("recent_vaults",paths);Json.write(Path.of("app.json"),updated);synchronized(cfg){cfg.put("recent_vaults",paths);}recent.getItems().setAll(paths);}
            catch(Exception ex){error(ex);}
        });
        recent.setOnMouseClicked(ev->{if(ev.getClickCount()==2)select.fire();});
        Label title=new Label("Your vaults");title.getStyleClass().add("home-title");
        Label description=new Label("Create an empty vault to begin with your own note, a starter library or Wikipedia. Or open an existing vault in place. Forgetting a vault never deletes its files.");description.setWrapText(true);
        VBox body=new VBox(14,title,description,bar(button("Create vault…",this::createVault),button("Open existing…",this::openVault)),recent,bar(select,forget));
        body.setPadding(new Insets(26));body.setMaxWidth(850);VBox.setVgrow(recent,Priority.ALWAYS);return body;
    }
    void manageVaults(){
        if(e==null){showVaultManager();return;}
        if(!readyToChangeVault())return;
        // The manager is a regular view, so switching uses the same workflow as cold start.
        String key="Vault manager";Node prior=pages.get(key);
        if(prior==null){prior=vaultManagerContent();pages.put(key,prior);}
        workspace.open(key,prior);
    }
    void showVaultManager(){
        root=new BorderPane();root.getStyleClass().add("workspace");root.setCenter(vaultManagerContent());
        status=new Label("No active vault");root.setBottom(status);
        Scene scene=new Scene(root,1000,700);var css=FxApp.class.getResource("/chatterbox.css");if(css!=null)scene.getStylesheets().add(css.toExternalForm());
        stage.setScene(scene);applyAppearance(theme);stage.setTitle("Chatterbox · Vaults");stage.setOnCloseRequest(ev->{if(importing)ev.consume();else Platform.exit();});stage.show();
    }
    void detachVaultViews(){
        if(timer!=null)timer.stop();if(liveTimer!=null)liveTimer.stop();if(settingsPane!=null){settingsPane.disposed=true;settingsPane.speech.dispose();}
        preview.stop();disposeWorkspace();if(graph!=null)graph.dispose();if(selectionResults!=null)selectionResults.close();
        editors.values().forEach(ed->ed.pane().dispose());editors.clear();if(traceDetail!=null)traceDetail.dispose();
        workspace=null;graph=null;selectionResults=null;settingsPane=null;timer=null;liveTimer=null;
    }
    void closeVault(){
        if(e==null||!readyToChangeVault()||!confirmVaultExit())return;
        Engine old=e;var cfg=Json.copy(old.config);remember(cfg,v.root);cfg.put("vault","");
        try{Json.write(Path.of("app.json"),cfg);}catch(IOException ex){error(ex);return;}
        importing=true;root.setDisable(true);detachVaultViews();status.setText("Closing vault…");
        Thread.startVirtualThread(()->{old.close();Platform.runLater(()->{e=null;v=null;detachedConfig=cfg;importing=false;showVaultManager();});});
    }
    Optional<String> importDestination(String title,String defaultFolder,boolean rootMerge){
        Dialog<String> dialog=new Dialog<>();dialog.initOwner(stage);dialog.setTitle(title);dialog.setHeaderText("Choose where to place imported material");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);
        TextField path=new TextField(defaultFolder);path.setPromptText("Folder relative to vault root");
        CheckBox merge=new CheckBox(rootMerge?"Import to root (merge)":"Import to root");
        path.disableProperty().bind(merge.selectedProperty());Label message=new Label("Existing files are never overwritten.");message.setWrapText(true);
        VBox box=new VBox(10,new Label("Destination folder"),path,merge,message);box.setPadding(new Insets(12));dialog.getDialogPane().setContent(box);
        Node ok=dialog.getDialogPane().lookupButton(ButtonType.OK);
        ok.addEventFilter(javafx.event.ActionEvent.ACTION,ev->{try{Imports.destination(v,merge.isSelected()?"":path.getText());if(!merge.isSelected()&&path.getText().isBlank())throw new IOException("Select the root option or enter a folder.");}catch(Exception ex){message.setText(ex.getMessage());ev.consume();}});
        dialog.setResultConverter(b->b==ButtonType.OK?(merge.isSelected()?"":path.getText().strip()):null);return dialog.showAndWait();
    }
    void copyVault(){
        if(!readyToImport())return;Path p=chooseFolder("Import a vault as a copy");if(p==null)return;
        try{importDestination("Import vault",Imports.defaultVaultDestination(p),true).ifPresent(destination->runImport(()->Imports.copyVault(v,p,destination)));}
        catch(IOException ex){error(ex);}
    }
    void importChatGPT(){
        if(!readyToImport())return;FileChooser d=new FileChooser();d.setTitle("Import ChatGPT data export");
        d.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("ChatGPT export (ZIP or JSON)","*.zip","*.json"));var f=d.showOpenDialog(stage);if(f==null)return;
        importDestination("Import ChatGPT conversations","Conversations/ChatGPT",false).ifPresent(destination->runImport(()->Imports.chatGpt(v,f.toPath(),destination)));
    }
    interface ImportTask{Imports.Result run()throws Exception;}
    void runImport(ImportTask task){if(!readyToImport())return;importing=true;root.setDisable(true);status.setText("Importing and indexing…");Thread.startVirtualThread(()->{try{var result=task.run();Platform.runLater(()->{importing=false;root.setDisable(false);e.status="Import: "+result;e.diagnostics.write("import_complete","result",e.diagnostics.detailed?result.toString():null);refresh();showPage("Wander");Alert a=new Alert(Alert.AlertType.INFORMATION,result.toString(),ButtonType.OK);a.initOwner(stage);a.setHeaderText("Import complete");a.show();});}catch(Exception ex){Platform.runLater(()->{importing=false;root.setDisable(false);e.status="Import interrupted; completed files retained";e.diagnostics.exception("import",ex);refresh();error(ex);});}});}
    void importCatalog(){if(!readyToImport())return;var chooser=new FileChooser();chooser.setTitle("Import question catalog");var file=chooser.showOpenDialog(stage);if(file!=null)importDestination("Import question catalog","Imported/Question catalogs",false).ifPresent(destination->runImport(()->e.importCatalog(file.toPath(),destination)));}
    interface Task{void run()throws Exception;}void async(Task r){Thread.startVirtualThread(()->{try{r.run();}catch(Exception ex){Platform.runLater(()->error(ex));}});}
    void error(Exception ex){if(e!=null)e.diagnostics.exception("UI operation",ex);var a=new Alert(Alert.AlertType.ERROR,Objects.toString(ex.getMessage(),ex.toString()),ButtonType.OK);a.initOwner(stage);a.setHeaderText("Chatterbox");a.show();}
    void shutdown(){if(closing||importing||questionSaving||!chatsIdle())return;if(questionDirty&&!accept("Discard unsaved question changes?","Save your question first to keep the changes."))return;for(var ed:List.copyOf(editors.values()))if(!confirm(ed))return;closing=true;settingsPane.disposed=true;settingsPane.speech.dispose();timer.stop();liveTimer.stop();preview.stop();disposeWorkspace();graph.dispose();selectionResults.close();e.pause();status.setText("Pausing background work…");root.setDisable(true);Thread.startVirtualThread(()->{e.close();Platform.runLater(()->{stage.hide();Platform.exit();});});}
    @Override public void stop(){if(settingsPane!=null){settingsPane.disposed=true;settingsPane.speech.dispose();}if(timer!=null)timer.stop();if(liveTimer!=null)liveTimer.stop();preview.stop();disposeWorkspace();if(graph!=null)graph.dispose();if(selectionResults!=null)selectionResults.close();if(e!=null&&!closing)e.close();}
}
