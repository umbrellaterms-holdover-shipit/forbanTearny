package maritime;

import java.awt.*;
import java.awt.event.*;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.plaf.basic.BasicScrollBarUI;

/** Shared maritime dashboard palette and controls. */
final class HarborUI06 {
    static final Color BG=new Color(12,25,36),PANEL=new Color(20,39,51),LINE=new Color(48,70,82),
        WHITE=new Color(231,244,245),MUTED=new Color(137,169,178),AQUA=new Color(90,213,199),GOLD=new Color(234,185,105);
    static final Font FONT=new Font(Font.SANS_SERIF,Font.PLAIN,15);
    static JLabel label(String text,int size,Color color){
        JLabel l=new JLabel(text);l.setFont(FONT.deriveFont((float)size));l.setForeground(color);return l;
    }
    static JPanel panel(LayoutManager layout){var p=new JPanel(layout);p.setBackground(BG);return p;}
    static JPanel card(LayoutManager layout){
        var p=new JPanel(layout);p.setBackground(PANEL);
        p.setBorder(new CompoundBorder(new LineBorder(LINE,1,true),new EmptyBorder(18,18,18,18)));return p;
    }
    static JTextField field(String value){
        var f=new JTextField(value);f.setBackground(BG);f.setForeground(WHITE);f.setCaretColor(AQUA);
        f.setSelectionColor(LINE);f.setSelectedTextColor(WHITE);f.setFont(FONT);
        f.setBorder(new CompoundBorder(new LineBorder(LINE,1,true),new EmptyBorder(9,12,9,12)));return f;
    }
    static JTextArea note(String value){
        var t=new JTextArea(value);t.setFont(FONT);t.setForeground(MUTED);t.setBackground(PANEL);
        t.setEditable(false);t.setLineWrap(true);t.setWrapStyleWord(true);t.setBorder(null);return t;
    }
    static JButton button(String label,boolean primary){
        JButton b=new JButton(label){
            protected void paintComponent(Graphics raw){
                Graphics2D g=(Graphics2D)raw.create();
                try{
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    var model=getModel();
                    Color fill=!isEnabled()?PANEL:primary?(model.isPressed()?AQUA.darker():model.isRollover()?AQUA.brighter():AQUA):(model.isRollover()?LINE:PANEL);
                    g.setColor(fill);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,12,12);
                    g.setColor(isFocusOwner()?GOLD:primary?AQUA:LINE);g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,12,12);
                    g.setFont(getFont());g.setColor(!isEnabled()?MUTED:primary?BG:WHITE);
                    var fm=g.getFontMetrics();g.drawString(getText(),(getWidth()-fm.stringWidth(getText()))/2,(getHeight()-fm.getHeight())/2+fm.getAscent());
                }finally{g.dispose();}
            }
        };
        b.setFont(FONT.deriveFont(Font.BOLD,14));b.setContentAreaFilled(false);b.setBorderPainted(false);
        b.setFocusPainted(false);b.setOpaque(false);b.setRolloverEnabled(true);b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setMargin(new Insets(11,22,11,22));b.setPreferredSize(new Dimension(Math.max(120,label.length()*8+40),42));return b;
    }
    static JScrollPane scroll(JComponent c){
        var s=new JScrollPane(c);s.setBorder(new LineBorder(LINE,1,true));s.getViewport().setBackground(PANEL);
        for(var bar:new JScrollBar[]{s.getVerticalScrollBar(),s.getHorizontalScrollBar()}){
            bar.setBackground(PANEL);
            bar.setUI(new BasicScrollBarUI(){
                protected void configureScrollBarColors(){thumbColor=LINE;trackColor=PANEL;}
                protected JButton createDecreaseButton(int orientation){return emptyArrow();}
                protected JButton createIncreaseButton(int orientation){return emptyArrow();}
                JButton emptyArrow(){var b=new JButton();b.setPreferredSize(new Dimension(0,0));return b;}
                protected void paintThumb(Graphics raw,JComponent c,Rectangle r){
                    if(r.isEmpty()||!scrollbar.isEnabled())return;
                    var g=(Graphics2D)raw.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setColor(isThumbRollover()?AQUA:LINE);g.fillRoundRect(r.x+2,r.y+2,Math.max(0,r.width-4),Math.max(0,r.height-4),8,8);g.dispose();
                }
            });
            bar.setPreferredSize(new Dimension(12,12));
        }
        return s;
    }
    static <T> void list(JList<T> list){
        list.setBackground(PANEL);list.setForeground(WHITE);list.setSelectionBackground(LINE);list.setSelectionForeground(AQUA);
        list.setFont(FONT);list.setFixedCellHeight(46);list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setCellRenderer(new DefaultListCellRenderer(){
            public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean selected,boolean focus){
                JLabel label=(JLabel)super.getListCellRendererComponent(l,v,i,selected,focus);
                label.setBorder(new EmptyBorder(4,14,4,12));label.setFont(FONT);label.setBackground(selected?LINE:PANEL);
                label.setForeground(selected?AQUA:WHITE);return label;
            }
        });
    }
    static JDialog dialog(Window owner,String title,JComponent body){
        JDialog d=new JDialog(owner,title,Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);d.setContentPane(body);d.pack();d.setLocationRelativeTo(owner);return d;
    }
    static String prompt(Window owner,String title,String message,String initial){
        var p=panel(new BorderLayout(12,16));p.setBorder(new EmptyBorder(24,24,24,24));
        var f=field(initial);f.setColumns(32);p.add(label(message,16,WHITE),BorderLayout.NORTH);p.add(f,BorderLayout.CENTER);
        var buttons=panel(new FlowLayout(FlowLayout.RIGHT,8,0));var cancel=button("Cancel",false);var ok=button("Confirm",true);buttons.add(cancel);buttons.add(ok);p.add(buttons,BorderLayout.SOUTH);
        var d=dialog(owner,title,p);String[] value={null};
        cancel.addActionListener(e->d.dispose());ok.addActionListener(e->{value[0]=f.getText();d.dispose();});d.getRootPane().setDefaultButton(ok);d.setVisible(true);return value[0];
    }
    static boolean confirm(Window owner,String title,String message,String action){
        var p=panel(new BorderLayout(12,16));p.setBorder(new EmptyBorder(24,24,24,24));
        var t=note(message);t.setBackground(BG);t.setColumns(42);t.setRows(3);p.add(t,BorderLayout.CENTER);
        var buttons=panel(new FlowLayout(FlowLayout.RIGHT,8,0));var cancel=button("Back",false);var ok=button(action,true);buttons.add(cancel);buttons.add(ok);p.add(buttons,BorderLayout.SOUTH);
        var d=dialog(owner,title,p);boolean[] yes={false};cancel.addActionListener(e->d.dispose());ok.addActionListener(e->{yes[0]=true;d.dispose();});d.setVisible(true);return yes[0];
    }
    static void alert(Window owner,String title,String message){
        var p=panel(new BorderLayout(12,16));p.setBorder(new EmptyBorder(24,24,24,24));
        var t=note(message);t.setBackground(BG);t.setColumns(48);t.setRows(4);p.add(t,BorderLayout.CENTER);
        var buttons=panel(new FlowLayout(FlowLayout.RIGHT,8,0));var ok=button("Close",true);buttons.add(ok);p.add(buttons,BorderLayout.SOUTH);
        var d=dialog(owner,title,p);ok.addActionListener(e->d.dispose());d.setVisible(true);
    }
    private HarborUI06(){}
}
