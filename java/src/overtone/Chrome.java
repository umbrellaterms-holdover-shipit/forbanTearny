package overtone;

import javax.swing.*;
import javax.swing.plaf.basic.*;
import java.awt.*;
import java.awt.geom.Path2D;

final class Chrome {
    static final Color BG=Overtone.BG, PANEL=Overtone.PANEL, INK=Overtone.INK, EDGE=Overtone.EDGE;
    static void install(){
        try{UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());}catch(Exception ignored){}
        for(String key:new String[]{"control","Panel.background","TabbedPane.background","PopupMenu.background","MenuItem.background","RadioButtonMenuItem.background","ScrollPane.background","Viewport.background","OptionPane.background","FileChooser.background","Label.background","ToggleButton.background","Slider.background"})UIManager.put(key,PANEL);
        for(String key:new String[]{"Label.foreground","Button.foreground","ToggleButton.foreground","MenuItem.foreground","RadioButtonMenuItem.foreground","TabbedPane.foreground","OptionPane.messageForeground","List.foreground","TextField.foreground"})UIManager.put(key,INK);
        UIManager.put("MenuItem.selectionBackground",new Color(0x302849));UIManager.put("MenuItem.selectionForeground",INK);UIManager.put("RadioButtonMenuItem.selectionBackground",new Color(0x302849));UIManager.put("RadioButtonMenuItem.selectionForeground",INK);
        UIManager.put("List.background",BG);UIManager.put("TextField.background",BG);UIManager.put("TabbedPane.contentAreaColor",BG);UIManager.put("TabbedPane.selected",new Color(0x20273B));UIManager.put("TabbedPane.focus",Overtone.ACTIVE);
        UIManager.put("Button.font",new Font("Dialog",Font.PLAIN,12));UIManager.put("Label.font",new Font("Dialog",Font.PLAIN,12));
    }
    static void style(AbstractButton b){b.setBackground(b.isSelected()?new Color(0x393052):PANEL);b.setForeground(INK);b.setContentAreaFilled(false);b.setOpaque(true);b.setFocusPainted(false);b.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(EDGE),BorderFactory.createEmptyBorder(6,9,6,9)));b.addItemListener(e->b.setBackground(b.isSelected()?new Color(0x393052):PANEL));}
    static final class WaveIcon implements Icon {public int getIconWidth(){return 38;}public int getIconHeight(){return 24;}public void paintIcon(Component c,Graphics graphics,int x,int y){Graphics2D g=(Graphics2D)graphics.create();g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);g.translate(x,y);g.setPaint(new GradientPaint(0,0,new Color(0xA15AFF),38,24,new Color(0x36DFFF)));g.setStroke(new BasicStroke(2.5f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));Path2D p=new Path2D.Double();p.moveTo(2,12);p.curveTo(9,-2,14,-2,20,12);p.curveTo(26,26,30,26,36,12);g.draw(p);g.dispose();}}
    static final class Tabs extends BasicTabbedPaneUI {
        @Override protected void installDefaults(){super.installDefaults();tabInsets=new Insets(5,10,5,10);selectedTabPadInsets=new Insets(0,0,0,0);tabAreaInsets=new Insets(0,0,0,0);contentBorderInsets=new Insets(0,0,0,0);}
        @Override protected void paintTabBackground(Graphics g,int placement,int index,int x,int y,int w,int h,boolean selected){g.setColor(selected?new Color(0x20273B):PANEL);g.fillRect(x,y,w,h);if(selected){g.setColor(Overtone.ACTIVE);g.fillRect(x,y+h-2,w,2);}}
        @Override protected void paintTabBorder(Graphics g,int p,int i,int x,int y,int w,int h,boolean s){}
        @Override protected void paintFocusIndicator(Graphics g,int p,Rectangle[] rs,int i,Rectangle ir,Rectangle tr,boolean s){}
        @Override protected void paintContentBorder(Graphics g,int p,int i){}
    }
    static final class Split extends BasicSplitPaneUI {
        @Override public BasicSplitPaneDivider createDefaultDivider(){return new BasicSplitPaneDivider(this){@Override public void paint(Graphics g){g.setColor(BG);g.fillRect(0,0,getWidth(),getHeight());g.setColor(EDGE);if(orientation==JSplitPane.HORIZONTAL_SPLIT){g.fillRect(getWidth()/2,0,1,getHeight());}else g.fillRect(0,getHeight()/2,getWidth(),1);}};}
    }
}
