package toys;

import javax.swing.*;
import javax.swing.plaf.basic.*;
import java.awt.*;
import java.awt.geom.Path2D;

/** Local chrome, deliberately does not change the rest of Playground's look and feel. */
final class AtlasChrome {
    static final Color BG=new Color(8,13,23), PANEL=new Color(18,27,40), INK=new Color(222,237,240),
        MUTED=new Color(139,170,182), EDGE=new Color(40,59,72), ACCENT=new Color(104,225,198), VIOLET=new Color(165,142,240);
    static final Font SMALL=new Font(Font.SANS_SERIF,Font.PLAIN,12);
    static void style(AbstractButton b){
        b.setFont(SMALL);b.setForeground(INK);b.setBackground(PANEL);b.setOpaque(false);b.setFocusPainted(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setUI(new BasicButtonUI(){
            @Override public void paint(Graphics graphics,JComponent c){
                Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                var m=b.getModel();boolean selected=m.isSelected(),hot=m.isRollover()||m.isPressed();
                g.setColor(selected?new Color(36,74,73):hot?new Color(36,47,65):PANEL);
                g.fillRoundRect(0,0,Math.max(0,b.getWidth()-1),Math.max(0,b.getHeight()-1),10,10);
                g.setColor(selected||b.isFocusOwner()?ACCENT:EDGE);g.drawRoundRect(0,0,Math.max(0,b.getWidth()-1),Math.max(0,b.getHeight()-1),10,10);
                g.dispose();super.paint(graphics,c);
            }
        });
        b.setContentAreaFilled(false);b.setBorder(BorderFactory.createEmptyBorder(5,9,5,9));b.setRolloverEnabled(true);
    }
    static JButton button(String text,Runnable task){JButton b=new JButton(text);style(b);b.addActionListener(e->task.run());return b;}
    static JPanel row(){JPanel p=new JPanel(new FlowLayout(FlowLayout.LEFT,6,3));p.setOpaque(false);return p;}
    static JPanel section(String name,Component... controls){
        JPanel panel=new JPanel(new BorderLayout(0,3));panel.setOpaque(false);
        JLabel label=new JLabel(name);label.setFont(new Font(Font.SANS_SERIF,Font.BOLD,10));label.setForeground(MUTED);
        JPanel row=row();for(Component c:controls)row.add(c);panel.add(label,BorderLayout.NORTH);panel.add(row);return panel;
    }
    static JScrollPane strip(JComponent c){
        JScrollPane s=new JScrollPane(c,ScrollPaneConstants.VERTICAL_SCROLLBAR_NEVER,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        s.setBorder(null);s.setOpaque(false);s.getViewport().setOpaque(false);s.getHorizontalScrollBar().setUnitIncrement(24);
        Dimension d=c.getPreferredSize();s.setPreferredSize(new Dimension(100,d.height+15));return s;
    }
    static JLabel grip(String text){
        JLabel l=new JLabel("⠿  "+text);l.setForeground(INK);l.setFont(SMALL);l.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(EDGE),BorderFactory.createEmptyBorder(5,8,5,8)));
        l.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));return l;
    }
    static final class Mark implements Icon {
        public int getIconWidth(){return 42;}public int getIconHeight(){return 34;}
        public void paintIcon(Component c,Graphics graphics,int x,int y){
            Graphics2D g=(Graphics2D)graphics.create();g.translate(x,y);g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            g.setStroke(new BasicStroke(1.7f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.setPaint(new GradientPaint(0,0,VIOLET,42,34,ACCENT));
            for(int k=0;k<3;k++){Path2D p=new Path2D.Double();p.moveTo(2,17);p.quadTo(20,1+k*9,40,17);p.quadTo(20,33-k*9,2,17);g.draw(p);}
            g.dispose();
        }
    }
    static final class Tabs extends BasicTabbedPaneUI {
        @Override protected void installDefaults(){super.installDefaults();tabInsets=new Insets(4,7,4,7);selectedTabPadInsets=new Insets(0,0,0,0);tabAreaInsets=new Insets(0,0,0,0);contentBorderInsets=new Insets(0,0,0,0);}
        @Override protected void paintTabBackground(Graphics g,int p,int i,int x,int y,int w,int h,boolean selected){g.setColor(selected?new Color(29,46,58):PANEL);g.fillRect(x,y,w,h);if(selected){g.setColor(ACCENT);g.fillRect(x,y+h-2,w,2);}}
        @Override protected void paintTabBorder(Graphics g,int p,int i,int x,int y,int w,int h,boolean s){}
        @Override protected void paintFocusIndicator(Graphics g,int p,Rectangle[] r,int i,Rectangle ir,Rectangle tr,boolean s){}
        @Override protected void paintContentBorder(Graphics g,int p,int i){}
    }
    static final class Split extends BasicSplitPaneUI {
        @Override public BasicSplitPaneDivider createDefaultDivider(){return new BasicSplitPaneDivider(this){@Override public void paint(Graphics g){g.setColor(BG);g.fillRect(0,0,getWidth(),getHeight());g.setColor(EDGE);if(orientation==JSplitPane.HORIZONTAL_SPLIT)g.drawLine(getWidth()/2,0,getWidth()/2,getHeight());else g.drawLine(0,getHeight()/2,getWidth(),getHeight()/2);}};}
    }
}
