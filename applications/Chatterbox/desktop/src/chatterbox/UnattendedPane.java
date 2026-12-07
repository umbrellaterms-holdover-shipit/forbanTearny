package chatterbox;

import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import java.util.*;
import java.util.function.Consumer;

final class UnattendedPane extends VBox {
    private final UnattendedWork work;
    private final Consumer<Exception> error;
    private final TextField usd=new TextField(),requests=new TextField(),minutes=new TextField();
    private final Map<UnattendedWork.Task,CheckBox> choices=new EnumMap<>(UnattendedWork.Task.class);
    private final Button arm=new Button("Save & arm"),pause=new Button("Pause"),reconcile=new Button("Reconcile uncertain charge…");
    private final Label status=new Label(),usage=new Label(),next=new Label();
    private final ListView<String> history=new ListView<>();
    UnattendedPane(UnattendedWork work,Consumer<Exception> error){
        this.work=work;this.error=error;setSpacing(12);setPadding(new Insets(18));setMaxWidth(900);
        Label title=new Label("Unattended intelligence");title.getStyleClass().add("view-heading");
        Label help=new Label("Oxygen can work without an open graph or chat window. Choose the operations you authorize. This optional rotation runs one scheduled operation at a time, independently of other activities, then waits the selected interval. Paid work never automatically re-arms on restart.");help.setWrapText(true);
        var descriptions=Map.of(
            UnattendedWork.Task.WANDER,"Wander · grow the archive and listening catalog",
            UnattendedWork.Task.ANTS,"Ants · remodel actual local graph neighborhoods",
            UnattendedWork.Task.CURIOSITY,"Curiosity · investigate recent journals, sessions and chats",
            UnattendedWork.Task.CLEANUP,"Cleanup · remove proven obsolete link-list remnants (no model)");
        VBox tasks=new VBox(6);
        for(var task:UnattendedWork.Task.values()){var box=new CheckBox(descriptions.get(task));choices.put(task,box);tasks.getChildren().add(SettingsPane.help(box,descriptions.get(task)+". Enable this operation in the rotation; it will not start until you explicitly arm unattended work."));}
        var settings=work.settings();usd.setText(Double.toString(settings.policy().usd()));requests.setText(Integer.toString(settings.policy().requests()));minutes.setText(Integer.toString(settings.minutes()));
        choices.forEach((task,box)->box.setSelected(settings.tasks().contains(task)));
        usd.setPrefColumnCount(6);requests.setPrefColumnCount(6);minutes.setPrefColumnCount(6);
        Label warning=new Label("Monthly USD allowance is an admission-control estimate, not a provider-enforced hard cap. Actual provider charges settle reservations. Unknown charges stop new scheduled requests until reconciled. Manual Chat and other manually initiated work are not included. Refresh model prices before arming, and set an independent provider-side key limit where available.");warning.setWrapText(true);
        Label consent=new Label("Paid operations may send excerpts from anywhere in this vault to the configured provider. Wander and ants may edit notes. Curiosity starts with recent activity records and can explore connected material. Cleanup changes only recorded, unchanged link-list remnants. Back up important material.");consent.setWrapText(true);
        arm.getStyleClass().add("primary-action");arm.setOnAction(ev->arm());
        pause.setOnAction(ev->{work.pause();refresh();});reconcile.setOnAction(ev->reconcile());
        for(Label label:List.of(status,usage,next))label.setWrapText(true);
        getChildren().addAll(title,help,tasks,new FlowPane(8,6,SettingsPane.help("Monthly USD","Estimated per-vault admission allowance for unattended requests. Not a guaranteed provider-side hard spending cap."),usd,SettingsPane.help("Monthly requests","Maximum number of unattended API reservations per calendar month."),requests,SettingsPane.help("Minutes between operations","Wait this long after completing or skipping an operation before starting the next one."),minutes),warning,consent,new FlowPane(8,6,arm,pause,reconcile),status,usage,next,new Label("Recent operations"),history,new Label("Log: "+work.logPath()));
        history.setPrefHeight(220);history.setPlaceholder(new Label("No operations recorded yet"));
        refresh();
    }
    private void arm(){
        try{
            var tasks=EnumSet.noneOf(UnattendedWork.Task.class);choices.forEach((task,box)->{if(box.isSelected())tasks.add(task);});
            var settings=new UnattendedWork.Settings(new UnattendedBudget.Policy(Double.parseDouble(usd.getText().strip()),Integer.parseInt(requests.getText().strip())),Integer.parseInt(minutes.getText().strip()),tasks);
            Alert confirm=new Alert(Alert.AlertType.CONFIRMATION,"Authorize these unattended operations in this vault for the current application session? Paid work uses the configured model and may incur charges. Manual work is outside this allowance.",ButtonType.OK,ButtonType.CANCEL);
            confirm.initOwner(getScene().getWindow());confirm.setHeaderText("Arm unattended intelligence");
            if(confirm.showAndWait().orElse(ButtonType.CANCEL)!=ButtonType.OK)return;
            work.configure(settings);work.arm();refresh();
        }catch(Exception ex){error.accept(ex);}
    }
    private void reconcile(){
        var unresolved=work.budget.unresolved();if(unresolved.isEmpty())return;
        ChoiceDialog<String> select=new ChoiceDialog<>(unresolved.getFirst(),unresolved);select.initOwner(getScene().getWindow());select.setHeaderText("Choose a reservation to reconcile with provider usage");
        select.showAndWait().ifPresent(row->{
            TextInputDialog input=new TextInputDialog();input.initOwner(getScene().getWindow());input.setHeaderText("Enter the verified actual USD charge (zero only if verified unbilled)");
            input.showAndWait().ifPresent(value->{try{work.reconcile(row.substring(0,row.indexOf(" · ")),Double.parseDouble(value.strip()));refresh();}catch(Exception ex){error.accept(ex);}});
        });
    }
    void refresh(){
        boolean locked=work.armed()||work.running();
        for(var box:choices.values())box.setDisable(locked);
        usd.setDisable(locked);requests.setDisable(locked);minutes.setDisable(locked);arm.setDisable(locked);pause.setDisable(!locked);
        var s=work.budget.snapshot();
        reconcile.setDisable(locked||s.uncertain()==0);
        status.setText(work.status());
        usage.setText(String.format(Locale.ROOT,"%s · $%.6f settled / $%.2f allowance · $%.6f reserved · %d / %d requests · %d unresolved across all months",s.month(),s.charged(),work.settings().policy().usd(),s.reserved(),s.requests(),work.settings().policy().requests(),s.uncertain()));
        var rows=work.recentOperations();if(!rows.equals(history.getItems()))history.getItems().setAll(rows);
        next.setText("Active: "+work.activeName()+(work.armed()?" · Next eligible: "+work.due().atZone(java.time.ZoneId.systemDefault()).toLocalDateTime().withNano(0):""));
    }
}
