package chatterbox;

import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.util.Duration;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.io.IOException;
import java.nio.file.Path;
import javafx.stage.FileChooser;
import java.util.*;
import static chatterbox.Json.*;

final class SettingsPane extends VBox {
    final Engine engine; final Runnable saved; final java.util.function.Consumer<Exception> error;
    final ComboBox<ModelCatalog.Model> main=new ComboBox<>(),navigation=new ComboBox<>(),novelty=new ComboBox<>();
    final TextField maxTokens=new TextField(),retryTokens=new TextField(),passageChars=new TextField(),requestChars=new TextField();
    final SpeechPane speech;
    final CheckBox selectionSearch=new CheckBox("Enable select-to-search"),selectionLimit=new CheckBox("Limit selection length"),ctrlNewTab=new CheckBox("Ctrl+Click to open new tab");
    final TextField activityWorkers=new TextField(),activityCapacity=new TextField(),inferenceConcurrency=new TextField();
    final TextField selectionMaximum=new TextField();final Label readingStatus=new Label();
    final CheckBox disableReasoning=new CheckBox("Disable model reasoning where supported");
    final CheckBox retryInvalid=new CheckBox("Retry invalid or truncated replies once");
    final PasswordField key=new PasswordField();final CheckBox fast=new CheckBox("Fast Wander (fewer navigation requests)"),detailed=new CheckBox("Include note excerpts and model responses in logs (private content)");
    final Label catalogStatus=new Label(),cost=new Label(),antCost=new Label(),current=new Label(),usagePath=new Label(),connectionStatus=new Label(),logStatus=new Label();
    final Button save=new Button("Save model settings"),reload=new Button("Refresh model list"),verify=new Button("Test saved key"),exportLog=new Button("Export diagnostic log…");
    boolean loading,statsRunning,initialized,disposed,verifying;
    SettingsPane(Engine engine,Runnable saved,java.util.function.Consumer<Exception> error){
        this.engine=engine;this.saved=saved;this.error=error;speech=new SpeechPane(engine);passageChars.setText(RouterReply.formatCount(n(engine.config,"note_context_chars",AppDefaults.PASSAGE)));requestChars.setText(RouterReply.formatCount(n(engine.config,"request_context_chars",AppDefaults.CONTEXT)));setSpacing(16);setPadding(new Insets(24));setMaxWidth(1050);
        var selectionPolicy=SelectionSearchPolicy.from(engine.config);
        ctrlNewTab.setSelected(LinkOpening.ctrlOpensNew(engine.config));selectionSearch.setSelected(selectionPolicy.enabled());selectionLimit.setSelected(selectionPolicy.limited());selectionMaximum.setText(Integer.toString(selectionPolicy.maximum()));
        selectionLimit.disableProperty().bind(selectionSearch.selectedProperty().not());selectionMaximum.disableProperty().bind(selectionSearch.selectedProperty().not().or(selectionLimit.selectedProperty().not()));
        selectionMaximum.setPrefColumnCount(8);readingStatus.setWrapText(true);
        Label heading=new Label("Settings");heading.getStyleClass().add("home-title");
        Label intro=wrap("Choose OpenRouter models. Prices below are USD per million input / output tokens, based on the latest fetched catalog. Actual costs can vary by provider, caching and context.");
        for(var box:List.of(main,navigation,novelty)){box.setMaxWidth(Double.MAX_VALUE);box.setVisibleRowCount(18);box.setOnAction(ev->refreshStats());}
        maxTokens.setText(RouterReply.formatCount(RouterReply.budget(engine.config,1)));retryTokens.setText(RouterReply.formatCount(RouterReply.budget(engine.config,2)));retryInvalid.setSelected(RouterReply.retryEnabled(engine.config));retryTokens.disableProperty().bind(retryInvalid.selectedProperty().not());
        disableReasoning.setSelected(engine.disableReasoning());fast.setSelected(engine.fast());detailed.setSelected(engine.diagnostics.detailed);key.setPromptText(engine.apiKey().isBlank()?"OpenRouter API key":"Saved key available; leave blank to keep it");connectionStatus.setText(engine.apiKey().isBlank()?"No API key saved (optional)":engine.connectionStatus);connectionStatus.setWrapText(true);logStatus.setWrapText(true);logStatus.setText("Session log: "+engine.diagnostics.file);
        catalogStatus.setWrapText(true);cost.setWrapText(true);antCost.setWrapText(true);current.setWrapText(true);usagePath.setWrapText(true);
        usagePath.setText("Usage file: "+engine.usage.file.toAbsolutePath());
        save.getStyleClass().add("primary-action");save.setOnAction(ev->saveSettings(false));reload.setOnAction(ev->loadCatalog());verify.setOnAction(ev->testSavedKey());exportLog.setOnAction(ev->exportDiagnostics());
        VBox models=new VBox(9,new Label("MODELS"),intro,help("Discovery / default model","Used for discovery generation and as the default for navigation, novelty checks, Chat, investigations and ants unless overridden."),main,help("Navigation model (optional override)","Choose a different model for Wander navigation. Leave on Use default model to share the discovery model."),navigation,help("Novelty model (optional override)","Choose a model for deciding whether a proposed question repeats existing ideas. Leave on Use default model to share the discovery model."),novelty,new FlowPane(10,6,reload,catalogStatus));models.getStyleClass().add("home-card");
        Hyperlink createKey=new Hyperlink("Create or manage an OpenRouter API key");createKey.setOnAction(ev->{try{java.awt.Desktop.getDesktop().browse(java.net.URI.create("https://openrouter.ai/keys"));}catch(Exception ex){error.accept(ex);}});
        VBox connection=new VBox(9,new Label("AI CONNECTION (OPTIONAL)"),wrap("OpenRouter is the service Chatterbox uses to contact language models. An API key is a private credential that authorizes requests billed to your OpenRouter account. You only need it for AI features such as Chat, Wander, ants and investigations. Reading, writing, local speech, graph browsing and Wikipedia work without a key."),
            help("OpenRouter API key","Create a key in your OpenRouter account, paste it here, then save model settings below. It is stored unencrypted in your local user profile, not your vault or repository. Leave blank to retain the saved key. Never share your key."),key,createKey,wrap("AI requests may send selected note excerpts to OpenRouter and incur charges."),verify,connectionStatus);connection.getStyleClass().add("home-card");
        VBox budgets=new VBox(9,new Label("GENERATION BUDGET"),wrap("Maximum completion tokens per API request, including reasoning tokens. This is a ceiling, not a target or a total Wander budget."),
            help(fast,FAST_HELP),help(disableReasoning,"Ask supported models not to spend tokens on reasoning. Independent of Fast Wander. Some providers require reasoning. Default: off."),
            help("Maximum output tokens","Maximum completion tokens per request, including reasoning. Default: 10,000. This is a limit, not a target."),maxTokens,
            help(retryInvalid,"For Wander, permit one extra paid request when the model returns invalid or truncated output. Default: off."),
            help("Maximum output tokens on retry","Completion-token ceiling for that extra request. Default: 10,000. Only used when retry is enabled."),retryTokens);budgets.getStyleClass().add("home-card");
        VBox accounting=new VBox(9,new Label("COST PER WANDER"),cost,wrap("One Wander is one exploration attempt, whether accepted or rejected. Historical averages exclude unfinished or uninstrumented runs. The projected cost applies the selected model rates to past recorded token usage; it is not a quote or a budget cap."),usagePath);accounting.getStyleClass().add("home-card");VBox antAccounting=new VBox(9,new Label("ANTS COST PER DAY OF USE"),antCost,wrap("Average recorded cost across local calendar days with recorded ant API attempts, including no-action and failed decisions. Inactive days do not dilute the average. Provider-reported prices take precedence over estimates; unknown charges are not included in recorded spend. Local movement is free. Older decisions lack action labels."),wrap("Usage file: "+engine.antUsage.file.toAbsolutePath()));antAccounting.getStyleClass().add("home-card");
        VBox logs=new VBox(9,new Label("DIAGNOSTICS"),wrap("Diagnostics record mode, phases, HTTP status, token usage, timings and exceptions. Note excerpts and model responses are excluded unless you enable detailed logging and save settings. Review exported logs before sharing."),help(detailed,"Include private note excerpts and model responses in diagnostic logs. Off by default. Review exported logs before sharing."),exportLog,logStatus);logs.getStyleClass().add("home-card");
        VBox context=new VBox(9,new Label("INPUT CONTEXT"),wrap("Long notes are sampled at different positions, or around search hits. These limits are characters, not model tokens. The full request is blocked before sending if it exceeds the configured character budget."),help("Characters per source passage","Maximum characters sampled from a single source note. Long notes are sampled at different positions or near search hits. Default: 8,000."),passageChars,help("Maximum system + user message characters per request","Maximum combined input characters before a request is rejected. Includes instructions and excerpts; characters are not tokens. Default: 36,000."),requestChars);context.getStyleClass().add("home-card");Button apply=new Button("Save all settings");apply.setOnAction(ev->saveSettings(true));
        Button saveSpeech=new Button("Save local speech settings");saveSpeech.setOnAction(ev->saveSpeechSettings());speech.getChildren().add(saveSpeech);
        Button saveReading=new Button("Save reading settings");saveReading.setOnAction(ev->saveReadingSettings());
        VBox reading=new VBox(9,new Label("READING & SEARCH"),help(ctrlNewTab,"Unchecked (default): click opens a new foreground tab, Ctrl+click opens in the current tab. Checked: click opens in the current tab, Ctrl+click opens a new background tab."),wrap("Automatically search for related notes when you select text. This never limits selecting or copying text, or searching explicitly."),help(selectionSearch,"Show related notes automatically after selecting text in the reader or editor. Turn off to disable the popup entirely."),help(selectionLimit,"Only automatically search selections at or below the configured number of characters. Uncheck for unlimited selection length."),help("Maximum selection characters","Selections longer than this do not trigger automatic search. Spaces and line breaks count. Default: 52."),selectionMaximum,saveReading,readingStatus);reading.getStyleClass().add("home-card");
        VBox modelActions=new VBox(8,save,current);modelActions.getStyleClass().add("home-card");
        var concurrency=ConcurrencySettings.from(engine.config);
        activityWorkers.setText(Integer.toString(concurrency.workers()));activityCapacity.setText(Integer.toString(concurrency.capacity()));inferenceConcurrency.setText(Integer.toString(concurrency.inference()));
        var concurrencyCard=new VBox(8,new Label("OXYGEN CONCURRENCY"),
            wrap("Applied when the vault is reopened. Current activity workers: "+engine.concurrency.workers()+"; current model request limit: "+engine.concurrency.inference()+"."),
            help("Concurrent activity workers","Maximum independent activity workers. 1–100. Default: 4."),activityWorkers,
            help("Admitted activities","Total running and queued activities, at least worker count and at most 1000. Default: 128."),activityCapacity,
            help("Concurrent model requests","Separate limit on paid inference requests. 1–100. Default: 4. Does not change spending authorization."),inferenceConcurrency);
        concurrencyCard.getStyleClass().add("home-card");
        getChildren().addAll(heading,reading,connection,models,budgets,context,concurrencyCard,modelActions,speech,accounting,antAccounting,logs,apply);fill(s(engine.config,"model",AppDefaults.MODEL),s(engine.config,"navigation_model"),s(engine.config,"novelty_model"));
    }
    static final String FAST_HELP="Shorten Wander to two navigation decisions by default, choose the highest-ranked unvisited search result without asking a model to choose, and combine navigation/discovery when they use the same model. Fewer requests, less model-directed exploration. Does not disable reasoning. Default: off.";
    static HBox help(String label,String explanation){return help(new Label(label),explanation);}
    static HBox help(Node control,String explanation){
        Button question=new Button("?");question.getStyleClass().add("setting-help");question.setAccessibleText("Help: "+explanation);
        Tooltip tip=new Tooltip(explanation);tip.setWrapText(true);tip.setMaxWidth(370);tip.setShowDelay(Duration.millis(200));tip.setShowDuration(Duration.seconds(30));question.setTooltip(tip);
        question.setOnAction(ev->{Alert a=new Alert(Alert.AlertType.INFORMATION,explanation,ButtonType.OK);a.setHeaderText("Setting help");if(question.getScene()!=null)a.initOwner(question.getScene().getWindow());a.show();});
        HBox row=new HBox(6,control,question);row.setAlignment(Pos.CENTER_LEFT);return row;
    }
    static Label wrap(String s){Label l=new Label(s);l.setWrapText(true);return l;}
    String selected(ComboBox<ModelCatalog.Model> box){return box.getValue()==null?"":box.getValue().id();}
    void fill(String a,String b,String c){fillBox(main,a,false);fillBox(navigation,b,true);fillBox(novelty,c,true);catalogStatus.setText(engine.models.entries.isEmpty()?"No cached catalog; refresh to load available models.":"Catalog: "+engine.models.updated);}
    void fillBox(ComboBox<ModelCatalog.Model> box,String id,boolean optional){
        var choices=new ArrayList<>(engine.models.choices(id));if(optional)choices.addFirst(new ModelCatalog.Model("","Use default model",null,null));box.getItems().setAll(choices);
        box.setCellFactory(l->new ListCell<>(){@Override protected void updateItem(ModelCatalog.Model m,boolean empty){super.updateItem(m,empty);setText(empty||m==null?null:m.id().isBlank()?"Use default model":m.toString());}});
        box.setButtonCell(new ListCell<>(){@Override protected void updateItem(ModelCatalog.Model m,boolean empty){super.updateItem(m,empty);setText(empty||m==null?null:m.id().isBlank()?"Use default model":m.toString());}});
        choices.stream().filter(m->m.id().equals(id)).findFirst().ifPresentOrElse(box::setValue,()->box.setValue(null));
    }
    void enter(){initialized=true;refreshStats();}
    void focusModel(){key.requestFocus();}
    void focusSpeech(){Platform.runLater(()->{if(disposed)return;for(javafx.scene.Parent p=getParent();p!=null;p=p.getParent())if(p instanceof ScrollPane scroll){double max=getHeight()-scroll.getViewportBounds().getHeight();if(max>0)scroll.setVvalue(Math.max(0,Math.min(1,speech.getLayoutY()/max)));break;}speech.type.requestFocus();});}
    void loadCatalog(){if(loading||disposed)return;loading=true;reload.setDisable(true);catalogStatus.setText("Fetching OpenRouter model catalog…");
        Thread.startVirtualThread(()->{String failure=null;try{engine.models.refresh(engine.http);}catch(Exception ex){failure=ex.getMessage();}String message=failure;Platform.runLater(()->{if(disposed)return;loading=false;reload.setDisable(false);String a=selected(main),b=selected(navigation),c=selected(novelty);fill(a,b,c);if(message!=null)catalogStatus.setText("Refresh failed: "+message+" · "+engine.models.updated);refreshStats();});});
    }
    void saveSettings(){saveSettings(true);}
    void saveSettings(boolean includeSpeech){
        if(engine.busy||verifying){current.setText("Pause the foreground exploration or wait for verification before changing settings.");return;}
        String a=selected(main),b=selected(navigation),c=selected(novelty);
        final int limit,retryLimit,passageLimit,requestLimit;
        try{limit=RouterReply.parseBudget(maxTokens.getText());retryLimit=RouterReply.parseBudget(retryTokens.getText());passageLimit=RouterReply.parseBudget(passageChars.getText());requestLimit=RouterReply.parseBudget(requestChars.getText());if(passageLimit>=requestLimit)throw new IllegalArgumentException("Passage size must be smaller than the request context budget.");}catch(IllegalArgumentException ex){current.setText(ex.getMessage());return;}
        try{
            var concurrency=new ConcurrencySettings(Integer.parseInt(activityWorkers.getText().strip()),Integer.parseInt(activityCapacity.getText().strip()),Integer.parseInt(inferenceConcurrency.getText().strip()));
            var cfg=Json.copy(engine.config);concurrency.apply(cfg);cfg.remove("api_key");cfg.put("model",a);cfg.put("navigation_model",b);cfg.put("novelty_model",c);cfg.put("fast_wander",fast.isSelected());cfg.put("disable_reasoning",disableReasoning.isSelected());cfg.put("mock",false);cfg.put("detailed_logs",detailed.isSelected());cfg.put("max_output_tokens",limit);cfg.put("retry_invalid_reply",retryInvalid.isSelected());cfg.put("retry_output_tokens",retryLimit);cfg.put("note_context_chars",passageLimit);cfg.put("request_context_chars",requestLimit);if(includeSpeech){speech.apply(cfg);readingPolicy().apply(cfg);cfg.put(LinkOpening.KEY,ctrlNewTab.isSelected());}
            if(!key.getText().isBlank())engine.saveKey(key.getText().strip());
            // Migrate any old app.json key before removing it.
            if(!s(engine.config,"api_key").isBlank()&&engine.sessionKey.isBlank())engine.saveKey(s(engine.config,"api_key"));
            Json.write(Path.of("app.json"),cfg);synchronized(engine){engine.config.remove("api_key");engine.config.putAll(cfg);}engine.diagnostics.detailed=detailed.isSelected();
            engine.diagnostics.write("settings_saved","mode","live","model",a,"navigation_model",b,"novelty_model",c,"detailed_logs",detailed.isSelected(),"disable_reasoning",disableReasoning.isSelected(),"max_output_tokens",limit,"retry_invalid_reply",retryInvalid.isSelected(),"retry_output_tokens",retryLimit);
            maxTokens.setText(RouterReply.formatCount(limit));retryTokens.setText(RouterReply.formatCount(retryLimit));passageChars.setText(RouterReply.formatCount(passageLimit));requestChars.setText(RouterReply.formatCount(requestLimit));
            key.clear();key.setPromptText(engine.apiKey().isBlank()?"OpenRouter API key":"Saved key available; leave blank to keep it");current.setText(engine.apiKey().isBlank()?"Settings saved. AI features are unavailable until an API key is added. Local features remain available.":"Model settings saved. Test the saved key to verify the connection.");connectionStatus.setText(engine.apiKey().isBlank()?"No API key saved (optional)":"Key saved. Test saved key to verify.");engine.connectionStatus=connectionStatus.getText();if(!concurrency.equals(engine.concurrency))current.setText(current.getText()+" Concurrency changes apply after reopening the vault.");saved.run();refreshStats();if(includeSpeech)Thread.startVirtualThread(engine::renderAll);
        }catch(IOException|IllegalArgumentException ex){error.accept(ex);}
    }
    private SelectionSearchPolicy readingPolicy(){
        String value=selectionMaximum.getText().strip();
        int maximum;
        try{maximum=Integer.parseInt(value);if(maximum<1)throw new NumberFormatException();}
        catch(NumberFormatException ex){
            if(selectionSearch.isSelected()&&selectionLimit.isSelected())throw new IllegalArgumentException("Enter a positive whole number for maximum selection characters.");
            maximum=SelectionSearchPolicy.from(engine.config).maximum();
        }
        return new SelectionSearchPolicy(selectionSearch.isSelected(),selectionLimit.isSelected(),maximum);
    }
    void saveReadingSettings(){
        if(disposed)return;
        try{
            var policy=readingPolicy();
            synchronized(engine){
                var cfg=engine.speechConfig();policy.apply(cfg);cfg.put(LinkOpening.KEY,ctrlNewTab.isSelected());
                if(!s(cfg,"api_key").isBlank()&&engine.sessionKey.isBlank())engine.saveKey(s(cfg,"api_key"));
                cfg.remove("api_key");Json.write(Path.of("app.json"),cfg);
                engine.config.remove("api_key");policy.apply(engine.config);engine.config.put(LinkOpening.KEY,ctrlNewTab.isSelected());
            }
            selectionMaximum.setText(Integer.toString(policy.maximum()));
            readingStatus.setText(!policy.enabled()?"Select-to-search disabled.":policy.limited()?"Select-to-search enabled for up to "+policy.maximum()+" characters.":"Select-to-search enabled without a length limit.");
            saved.run();
        }catch(IOException|IllegalArgumentException ex){readingStatus.setText(ex.getMessage());}
    }
    void saveSpeechSettings(){
        if(disposed||engine.busy||verifying){current.setText("Pause exploration or finish verification first.");return;}
        try{
            var cfg=engine.speechConfig();
            // Speech is local. Do not change provider credentials, model or fixture mode.
            if(b(cfg,"mock")){speech.status.setText("Fixture mode uses silent test audio; open or create a normal vault for speech.");return;}
            speech.apply(cfg);
            if(!s(cfg,"api_key").isBlank()&&engine.sessionKey.isBlank())engine.saveKey(s(cfg,"api_key"));cfg.remove("api_key");
            Json.write(Path.of("app.json"),cfg);synchronized(engine){engine.config.remove("api_key");engine.config.putAll(cfg);}
            speech.status.setText("Local speech settings saved.");saved.run();Thread.startVirtualThread(engine::renderAll);
        }catch(IOException|IllegalArgumentException ex){error.accept(ex);}
    }
    void testSavedKey(){
        if(verifying||disposed)return;String candidate=engine.apiKey();
        if(candidate.isBlank()){connectionStatus.setText("No API key saved. Paste one above and click Save model settings below. Local features remain available.");return;}
        verifying=true;verify.setDisable(true);save.setDisable(true);connectionStatus.setText("Verifying with OpenRouter…");
        Thread.startVirtualThread(()->{String message;try{message=engine.checkKey(candidate).message();}catch(Exception ex){message="Connection test failed: "+engine.diagnostics.redact(Objects.toString(ex.getMessage(),ex.getClass().getSimpleName()));}String result=message;engine.connectionStatus=result;Platform.runLater(()->{if(disposed)return;verifying=false;verify.setDisable(false);save.setDisable(engine.busy);connectionStatus.setText(result);});});
    }
    void exportDiagnostics(){
        if(engine.diagnostics.containsPrivateContent){Alert a=new Alert(Alert.AlertType.CONFIRMATION,"The log may include private excerpts from your vault and model responses. Review it before sharing.",ButtonType.OK,ButtonType.CANCEL);if(a.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;}
        FileChooser chooser=new FileChooser();chooser.setTitle("Save diagnostic log");chooser.setInitialFileName("chatterbox-diagnostics.jsonl");chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON lines log","*.jsonl"));var destination=chooser.showSaveDialog(getScene().getWindow());if(destination==null)return;
        try{engine.diagnostics.export(destination.toPath());logStatus.setText("Exported: "+destination);}catch(IOException ex){error.accept(ex);}
    }
    void refreshStats(){if(disposed)return;speech.status.setText(engine.speechStatus+" · "+engine.speechPending.size()+" queued");save.setDisable(engine.busy||verifying);if(!verifying&&!engine.connectionStatus.equals("Not verified"))connectionStatus.setText(engine.connectionStatus);if(!engine.diagnostics.failure.isBlank())logStatus.setText(engine.diagnostics.failure);if(statsRunning)return;statsRunning=true;String a=selected(main),b=selected(navigation),c=selected(novelty);
        Thread.startVirtualThread(()->{try{String antSummary;try{synchronized(engine.antUsage){var zone=java.time.ZoneId.systemDefault();antSummary=AntUsage.describe(AntUsage.read(engine.antUsage.file,zone,java.time.LocalDate.now(zone)));}}catch(Exception ex){antSummary="Ant usage ledger: "+ex.getMessage();}String antResult=antSummary;var s=engine.usage.stats(engine.models,a,b,c);Platform.runLater(()->{if(disposed)return;statsRunning=false;antCost.setText(antResult);if(!a.equals(selected(main))||!b.equals(selected(navigation))||!c.equals(selected(novelty))){refreshStats();return;}
            if(s.complete()==0){cost.setText("No completed live Wanders recorded yet. Run one to establish a cost baseline.");return;}
            String historical=s.priced()==0?"Unavailable":String.format(Locale.ROOT,"$%.6f / Wander (%d priced)",s.total()/s.priced(),s.priced());String projected=s.projected()==null?"Unavailable (missing price or token data)":String.format(Locale.ROOT,"$%.6f / Wander (%d samples)",s.projected(),s.projectedSamples());
            cost.setText(String.format(Locale.ROOT,"Historical cost (reported or estimated): %s%nProjected cost with selected models: %s%nAverage tokens: %,.0f input / %,.0f output%n%d completed attempts · %d accepted · %d partial/uninstrumented",historical,projected,s.averageInput(),s.averageOutput(),s.complete(),s.accepted(),s.incomplete()));});}catch(Exception ex){Platform.runLater(()->{if(!disposed){statsRunning=false;cost.setText("Usage ledger: "+ex.getMessage());}});}});
    }
}
