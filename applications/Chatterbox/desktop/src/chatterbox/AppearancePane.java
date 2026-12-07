package chatterbox;

import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import java.nio.file.*;
import java.util.*;
import java.util.function.Consumer;

/** UI-only settings persisted separately from provider credentials. */
final class AppearancePane extends VBox {
    static final Path FILE=Path.of("appearance.json");
    private final ComboBox<String> presets=new ComboBox<>();
    private final ColorPicker[] colors=new ColorPicker[8];
    private final Label status=new Label();
    private boolean updating;
    static Appearance.Theme load(){
        try{return Appearance.Theme.read(Json.read(FILE),Appearance.defaultTheme());}
        catch(Exception ex){return Appearance.defaultTheme();}
    }
    AppearancePane(Appearance.Theme initial,Consumer<Appearance.Theme> applied,Consumer<Exception> error){
        getStyleClass().add("appearance-card");
        Label heading=new Label("Appearance");heading.getStyleClass().add("view-heading");
        presets.getItems().setAll(Appearance.THEMES.keySet());presets.getItems().add("Custom");
        GridPane grid=new GridPane();grid.setHgap(12);grid.setVgap(6);
        String[] names={"Background","Surface","Raised controls","Borders","Text","Secondary text","Accent / links","Selection"};
        for(int i=0;i<names.length;i++){colors[i]=new ColorPicker();grid.add(SettingsPane.help(names[i],"Choose the "+names[i].toLowerCase(Locale.ROOT)+" color used across the workspace. Apply appearance saves your choice."),0,i);grid.add(colors[i],1,i);colors[i].setOnAction(ev->{if(!updating){presets.setValue("Custom");contrastStatus();}});}
        presets.setOnAction(ev->{if(updating)return;var selected=Appearance.THEMES.get(presets.getValue());if(selected!=null)fill(selected);});
        Button apply=new Button("Apply appearance");apply.getStyleClass().add("primary-action");apply.setOnAction(ev->{
            try{
                var theme=theme();Json.write(FILE,theme.json());applied.accept(theme);contrastStatus();
                if(theme.textContrast()>=4.5)status.setText("Appearance saved. Text contrast: "+String.format(Locale.ROOT,"%.1f:1",theme.textContrast()));
            }catch(Exception ex){error.accept(ex);}
        });
        status.setWrapText(true);Label note=new Label("Application colors apply across the workspace. Each listening field has its own palette and motion settings.");note.setWrapText(true);
        getChildren().addAll(heading,note,SettingsPane.help("Theme preset","Choose a ready-made theme or Custom to edit individual colors."),presets,grid,apply,status);fill(initial);
    }
    private void fill(Appearance.Theme theme){
        updating=true;
        try{
            String[] values={theme.background(),theme.surface(),theme.raised(),theme.border(),theme.text(),theme.muted(),theme.accent(),theme.selection()};
            for(int i=0;i<values.length;i++)colors[i].setValue(Color.web(values[i]));
            presets.setValue(Appearance.THEMES.entrySet().stream().filter(e->e.getValue().equals(theme)).map(Map.Entry::getKey).findFirst().orElse("Custom"));
        }finally{updating=false;}
        contrastStatus();
    }
    static String hex(Color color){return String.format(Locale.ROOT,"#%02x%02x%02x",Math.round(color.getRed()*255),Math.round(color.getGreen()*255),Math.round(color.getBlue()*255));}
    private Appearance.Theme theme(){
        String[] values=Arrays.stream(colors).map(p->hex(p.getValue())).toArray(String[]::new);
        return new Appearance.Theme(values[0],values[1],values[2],values[3],values[4],values[5],values[6],values[7]);
    }
    private void contrastStatus(){
        var theme=theme();double text=theme.textContrast(),link=Appearance.contrast(theme.accent(),theme.surface());
        status.setText((text<4.5||link<4.5?"Low contrast: consider changing text or accent colors. ":"")+"Text "+String.format(Locale.ROOT,"%.1f:1",text)+" · links "+String.format(Locale.ROOT,"%.1f:1",link));
    }
    static Optional<Appearance.Ocean> chooseOcean(javafx.stage.Window owner,Appearance.Ocean current){
        Dialog<Appearance.Ocean> dialog=new Dialog<>();dialog.initOwner(owner);dialog.setTitle("Sound-field colors");dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK,ButtonType.CANCEL);
        ComboBox<String> presets=new ComboBox<>();presets.getItems().setAll(Appearance.OCEANS.keySet());presets.getItems().add("Custom");
        ColorPicker[] pickers=new ColorPicker[6];GridPane grid=new GridPane();grid.setHgap(12);grid.setVgap(6);
        String[] labels={"Deep water","Low activity","High activity","Quiet speaker","Listener","Text"};
        boolean[] filling={false};
        for(int i=0;i<labels.length;i++){pickers[i]=new ColorPicker();grid.add(SettingsPane.help(labels[i],"Choose the "+labels[i].toLowerCase(Locale.ROOT)+" color for this listening field only."),0,i);grid.add(pickers[i],1,i);pickers[i].setOnAction(ev->{if(!filling[0])presets.setValue("Custom");});}
        Consumer<Appearance.Ocean> fill=palette->{
            filling[0]=true;try{
                String[] values={palette.background(),palette.low(),palette.high(),palette.speaker(),palette.player(),palette.text()};
                for(int i=0;i<values.length;i++)pickers[i].setValue(Color.web(values[i]));
                presets.setValue(Appearance.OCEANS.entrySet().stream().filter(e->e.getValue().equals(palette)).map(Map.Entry::getKey).findFirst().orElse("Custom"));
            }finally{filling[0]=false;}
        };
        presets.setOnAction(ev->{if(!filling[0]&&Appearance.OCEANS.containsKey(presets.getValue()))fill.accept(Appearance.OCEANS.get(presets.getValue()));});
        fill.accept(current);VBox box=new VBox(10,new Label("Only this field will change."),presets,grid);box.setPadding(new Insets(12));dialog.getDialogPane().setContent(box);
        dialog.setResultConverter(button->{if(button!=ButtonType.OK)return null;String[] v=Arrays.stream(pickers).map(p->hex(p.getValue())).toArray(String[]::new);return new Appearance.Ocean(v[0],v[1],v[2],v[3],v[4],v[5]);});
        return dialog.showAndWait();
    }
}
