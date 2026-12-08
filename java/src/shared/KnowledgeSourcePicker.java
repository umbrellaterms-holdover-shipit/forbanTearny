package shared;

import capabilities.OxygenKnowledge;
import javax.swing.*;
import java.awt.Component;
import java.util.List;

/** Common EDT-only session selection. Discovery and connection run on caller workers. */
public final class KnowledgeSourcePicker {
    private KnowledgeSourcePicker(){}
    public static OxygenKnowledge.Session choose(Component parent,List<OxygenKnowledge.Session> sessions){
        if(sessions.isEmpty()){
            JOptionPane.showMessageDialog(parent,"No running local Oxygen session. Open Chatterbox and start your vault first.","Chatterbox search",JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        Object selected=JOptionPane.showInputDialog(parent,"Choose an existing vault to search (read-only).",
            "Chatterbox search",JOptionPane.PLAIN_MESSAGE,null,sessions.toArray(),sessions.get(0));
        return selected instanceof OxygenKnowledge.Session session?session:null;
    }
}
