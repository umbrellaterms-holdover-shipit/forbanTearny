package shared;

import javax.swing.*;
import java.awt.*;
import java.nio.file.Path;
import java.util.Arrays;

/** Shared settings, opened from the common instrument header. No network on save. */
public final class PlaygroundSettings {
    private PlaygroundSettings(){}
    public static void show(JFrame owner){
        final Path root;
        try{root=RepositoryRoot.find();}
        catch(Exception e){UsageTelemetry.reportFailure(owner,"settings-open",e);JOptionPane.showMessageDialog(owner,"Open the repository root in IDEA first.","Settings",JOptionPane.ERROR_MESSAGE);return;}
        UsageTelemetry.nativeOperation(owner,"settings-open",false,true,0);
        JDialog dialog=new JDialog(owner,"Playground settings",true);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel content=new JPanel(new BorderLayout(14,14));content.setBorder(Theme.inset(18));content.setBackground(Theme.BG);
        JPanel header=new JPanel(new GridLayout(0,1,0,5));header.setOpaque(false);
        header.add(Theme.title("Playground settings"));
        header.add(Theme.caption("One local configuration for all instruments."));content.add(header,BorderLayout.NORTH);
        JPanel card=Theme.card();JPanel fields=new JPanel();fields.setLayout(new BoxLayout(fields,BoxLayout.Y_AXIS));fields.setOpaque(false);
        JLabel label=new JLabel("OpenRouter API key");label.setForeground(Theme.TEXT);label.setAlignmentX(Component.LEFT_ALIGNMENT);fields.add(label);
        JLabel state=Theme.caption("");state.setAlignmentX(Component.LEFT_ALIGNMENT);fields.add(state);
        fields.add(Box.createVerticalStrut(10));
        JPasswordField password=new JPasswordField(42);password.setAlignmentX(Component.LEFT_ALIGNMENT);
        password.setBackground(Theme.FIELD);password.setForeground(Theme.TEXT);password.setCaretColor(Theme.ACCENT);
        fields.add(password);fields.add(Box.createVerticalStrut(8));
        JLabel hint=Theme.caption("Paste a new key to save or replace it. Existing keys are never displayed.");
        hint.setAlignmentX(Component.LEFT_ALIGNMENT);fields.add(hint);
        JLabel privacy=Theme.caption("Stored locally, ignored by Git. Not written to telemetry or conversations.");
        privacy.setAlignmentX(Component.LEFT_ALIGNMENT);fields.add(privacy);
        card.add(fields,BorderLayout.CENTER);content.add(card,BorderLayout.CENTER);
        Runnable update=()->{
            try{
                var source=PlaygroundCredentials.source(root);
                state.setForeground(source==PlaygroundCredentials.Source.MISSING?Theme.MUTED:Theme.ACCENT);
                state.setText(switch(source){
                    case ENVIRONMENT->"Configured via environment variable (takes precedence)";
                    case PLAYGROUND->"Configured / shared saved key";
                    case LEGACY->"Configured / existing key file";
                    case MISSING->"Not configured";
                });
            }catch(Exception e){
                state.setText("Credential configuration unavailable");state.setForeground(Theme.MUTED);
                UsageTelemetry.reportFailure(owner,"settings-read",e);
            }
        };
        JPanel buttons=Theme.row();JButton save=Theme.action("Save key",()->{
            char[] key=password.getPassword();long began=System.nanoTime();boolean ok=false;
            try{
                PlaygroundCredentials.saveOpenRouterKey(root,key);ok=true;password.setText("");update.run();
                dialog.dispose();
            }catch(Exception e){
                state.setForeground(Theme.MUTED);
                state.setText(e instanceof IllegalArgumentException?"Enter a nonempty key without spaces.":"Could not save local credential.");
                UsageTelemetry.reportFailure(owner,"settings-save",e);
            }finally{
                Arrays.fill(key,'\0');
                UsageTelemetry.nativeOperation(owner,"settings-save",false,ok,(System.nanoTime()-began)/1_000_000);
            }
        });
        buttons.add(save);buttons.add(Theme.action("Cancel",dialog::dispose));
        content.add(buttons,BorderLayout.SOUTH);
        dialog.setContentPane(content);dialog.getRootPane().setDefaultButton(save);
        dialog.addWindowListener(new java.awt.event.WindowAdapter(){
            @Override public void windowClosed(java.awt.event.WindowEvent e){password.setText("");}
        });
        update.run();dialog.pack();dialog.setMinimumSize(new Dimension(580,270));dialog.setLocationRelativeTo(owner);dialog.setVisible(true);
    }
}
