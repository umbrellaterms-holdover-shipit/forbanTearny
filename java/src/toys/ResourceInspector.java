package toys;

import shared.PythonToy;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.util.Map;

public final class ResourceInspector {
    public static void main(String[] args){SwingUtilities.invokeLater(ResourceInspector::show);}
    public static void show(){
        shared.Theme.install();
        PythonToy toy=new PythonToy("Resource Inspector","config");
        DefaultTableModel paths=new DefaultTableModel(new Object[]{"Resource","Resolved local path"},0){
            @Override public boolean isCellEditable(int r,int c){return false;}
        };
        DefaultTableModel models=new DefaultTableModel(new Object[]{"Engine","Model","Present","Missing files / package"},0){
            @Override public boolean isCellEditable(int r,int c){return false;}
        };
        JTable pt=new JTable(paths),mt=new JTable(models);
        pt.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);pt.getColumnModel().getColumn(0).setPreferredWidth(110);pt.getColumnModel().getColumn(1).setPreferredWidth(720);
        mt.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);mt.getColumnModel().getColumn(3).setPreferredWidth(650);
        JLabel root=new JLabel("Project root: not inspected");
        Runnable refresh=()->toy.use("Inspecting local resources...",()->{
            var p=toy.worker();return java.util.List.of(p.call("toy","root"),p.call("toy","paths"),p.call("toy","models"));
        },result->{
            root.setText("Project root: "+result.get(0));paths.setRowCount(0);models.setRowCount(0);
            ((Map<?,?>)result.get(1)).forEach((k,v)->paths.addRow(new Object[]{k,v}));
            for(Object item:(java.util.List<?>)result.get(2)){
                Map<?,?> m=(Map<?,?>)item;models.addRow(new Object[]{m.get("engine"),m.get("model"),m.get("available"),m.get("missing")});
            }
            toy.status.setText("Presence checks only; no model loaded.");
        });
        JButton scan=new JButton("Refresh"),choose=new JButton("Inspect another root...");
        scan.addActionListener(e->refresh.run());
        choose.addActionListener(e->{
            if(!toy.ready()){toy.status.setText("Connect first");return;}
            JFileChooser c=new JFileChooser();c.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
            if(c.showOpenDialog(toy.frame)==JFileChooser.APPROVE_OPTION){
                String path=c.getSelectedFile().getAbsolutePath();
                toy.use("Changing inspection root...",()->toy.worker().call("toy","set-root",path),v->refresh.run());
            }
        });
        toy.onConnected(refresh);
        JPanel buttons=toy.connectionBar();buttons.add(scan);buttons.add(choose);
        JPanel top=new JPanel(new BorderLayout());top.add(buttons,BorderLayout.NORTH);top.add(root,BorderLayout.SOUTH);
        JTabbedPane tabs=new JTabbedPane();tabs.addTab("Paths",new JScrollPane(pt));tabs.addTab("Models",new JScrollPane(mt));
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(tabs,BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        shared.Theme.frame(toy.frame,"Resources / inventory","Local paths and model presence, without loading models.");
        toy.frame.setSize(900,480);toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);
    }
}
