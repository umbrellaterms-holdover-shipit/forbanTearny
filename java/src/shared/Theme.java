package shared;

import javax.swing.*;
import javax.swing.border.*;
import javax.swing.plaf.FontUIResource;
import java.awt.*;

public final class Theme {
    public static final Color BG=new Color(19,25,34), PANEL=new Color(29,38,49),
        FIELD=new Color(13,20,29), TEXT=new Color(225,234,241), MUTED=new Color(159,178,194),
        ACCENT=new Color(100,220,196), VIOLET=new Color(171,155,245), BORDER=new Color(53,68,84);
    private static boolean installed;
    private Theme(){}
    public static void install(){
        if(installed)return;
        installed=true;
        try{for(var laf:UIManager.getInstalledLookAndFeels())if("Nimbus".equals(laf.getName())){
            UIManager.setLookAndFeel(laf.getClassName());break;
        }}catch(Exception ignored){}
        UIManager.put("control",PANEL); UIManager.put("nimbusBase",new Color(48,68,84));
        UIManager.put("nimbusBlueGrey",new Color(55,72,88));
        UIManager.put("nimbusLightBackground",FIELD); UIManager.put("nimbusFocus",ACCENT);
        UIManager.put("nimbusSelectionBackground",new Color(44,104,106));
        UIManager.put("nimbusSelectedText",TEXT); UIManager.put("text",TEXT);
        UIManager.put("textForeground",TEXT); UIManager.put("info",PANEL);
        UIManager.put("defaultFont",new FontUIResource(Font.SANS_SERIF,Font.PLAIN,14));
        for(String key:new String[]{"Panel","Viewport","ScrollPane","TabbedPane","ToolBar","OptionPane","FileChooser"})
            UIManager.put(key+".background",BG);
        for(String key:new String[]{"Label","Button","CheckBox","RadioButton","TextField","TextArea","ComboBox","Spinner","Table","TableHeader","List","ToolTip","Menu","MenuItem","TabbedPane"})
            UIManager.put(key+".foreground",TEXT);
        for(String key:new String[]{"TextField","TextArea","Table","List","ComboBox"})
            UIManager.put(key+".background",FIELD);
        UIManager.put("Table.gridColor",BORDER); UIManager.put("Table.alternateRowColor",PANEL);
        UIManager.put("Table.selectionBackground",new Color(44,104,106));
        UIManager.put("Table.selectionForeground",TEXT);
    }
    public static Border inset(int n){return BorderFactory.createEmptyBorder(n,n,n,n);}
    public static JPanel row(){JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,8,6));p.setOpaque(false);return p;}
    public static JPanel card(){
        JPanel p=new JPanel(new BorderLayout(8,8));p.setBackground(PANEL);
        p.setBorder(BorderFactory.createCompoundBorder(new LineBorder(BORDER,1,true),inset(12)));return p;
    }
    public static JLabel title(String text){JLabel l=new JLabel(text);l.setFont(new Font(Font.SANS_SERIF,Font.BOLD,25));l.setForeground(TEXT);return l;}
    public static JLabel caption(String text){JLabel l=new JLabel(text);l.setForeground(MUTED);return l;}
    public static JButton action(String label,Runnable task){
        JButton b=new JButton(label){
            @Override protected void paintComponent(Graphics g){
                Graphics2D p=(Graphics2D)g.create();
                p.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                p.setColor(!isEnabled()?BORDER:getModel().isPressed()?new Color(53,132,122):getModel().isRollover()?new Color(61,100,109):new Color(42,69,79));
                p.fillRoundRect(0,0,getWidth()-1,getHeight()-1,13,13);
                p.setColor(isFocusOwner()?ACCENT:BORDER);p.drawRoundRect(0,0,getWidth()-1,getHeight()-1,13,13);
                p.dispose();super.paintComponent(g);
            }
        };
        b.setContentAreaFilled(false);b.setBorderPainted(false);b.setOpaque(false);
        b.setForeground(TEXT);b.setBorder(inset(10));b.setRolloverEnabled(true);b.addActionListener(e->task.run());
        return b;
    }
    public static void frame(JFrame f,String heading,String subtitle){
        Container content=f.getContentPane();
        if(!(content instanceof JComponent root)||!(root.getLayout() instanceof BorderLayout layout))return;
        Component old=layout.getLayoutComponent(BorderLayout.NORTH);
        if(old!=null)root.remove(old);
        JPanel header=new JPanel(new BorderLayout(0,9));header.setOpaque(false);
        JPanel labels=new JPanel(new GridLayout(0,1,0,3));labels.setOpaque(false);
        labels.add(title(heading));labels.add(caption(subtitle));
        JPanel headingRow=new JPanel(new BorderLayout(10,0));headingRow.setOpaque(false);
        headingRow.add(labels,BorderLayout.CENTER);
        headingRow.add(action("Settings",()->PlaygroundSettings.show(f)),BorderLayout.EAST);
        header.add(headingRow,BorderLayout.NORTH);
        if(old!=null)header.add(old,BorderLayout.CENTER);
        root.add(header,BorderLayout.NORTH);root.setBackground(BG);root.setBorder(inset(16));
        Component bottom=layout.getLayoutComponent(BorderLayout.SOUTH);
        if(bottom instanceof JLabel label){label.setForeground(MUTED);label.setBorder(BorderFactory.createEmptyBorder(10,2,0,2));}
        polish(root);
        UsageTelemetry.register(f);
    }
    private static void polish(Component c){
        if(c instanceof JTable t){t.setRowHeight(29);t.setShowVerticalLines(false);t.setIntercellSpacing(new Dimension(0,1));}
        if(c instanceof JTextArea t){t.setMargin(new Insets(9,10,9,10));t.setCaretColor(ACCENT);}
        if(c instanceof JScrollPane s)s.setBorder(new LineBorder(BORDER,1,true));
        if(c instanceof Container p)for(Component child:p.getComponents())polish(child);
    }
}
