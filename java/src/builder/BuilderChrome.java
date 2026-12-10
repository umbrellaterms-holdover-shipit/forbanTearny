package builder;

import shared.Theme;
import javax.swing.*;
import javax.swing.plaf.basic.BasicTabbedPaneUI;
import java.awt.*;

/** Local editor chrome, without changing the shared Swing look-and-feel. */
final class BuilderChrome {
    private BuilderChrome(){}
    static JButton button(String title,Runnable action){
        JButton b=Theme.action(title,action);
        b.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));
        b.setBorder(BorderFactory.createEmptyBorder(5,9,5,9));return b;
    }
    static void tabs(JTabbedPane pane){
        pane.setTabLayoutPolicy(JTabbedPane.SCROLL_TAB_LAYOUT);
        pane.setUI(new BasicTabbedPaneUI(){
            @Override protected void installDefaults(){
                super.installDefaults();tabInsets=new Insets(6,12,6,12);
                selectedTabPadInsets=new Insets(0,0,0,0);contentBorderInsets=new Insets(1,0,0,0);
                tabAreaInsets=new Insets(0,0,0,0);
            }
            @Override protected void paintTabBackground(Graphics g,int placement,int index,int x,int y,int w,int h,boolean selected){
                g.setColor(selected?Theme.PANEL:Theme.BG);g.fillRect(x,y,w,h);
                if(selected){g.setColor(Theme.ACCENT);g.fillRect(x+4,y+h-2,w-8,2);}
            }
            @Override protected void paintTabBorder(Graphics g,int placement,int index,int x,int y,int w,int h,boolean selected){}
            @Override protected void paintFocusIndicator(Graphics g,int placement,Rectangle[] rects,int index,Rectangle iconRect,Rectangle textRect,boolean selected){}
            @Override protected void paintContentBorder(Graphics g,int placement,int selectedIndex){}
        });
        pane.setForeground(Theme.TEXT);pane.setBackground(Theme.BG);pane.setFont(new Font(Font.SANS_SERIF,Font.PLAIN,12));
    }
    static void split(JSplitPane split){
        split.setBorder(null);split.setDividerSize(5);split.setContinuousLayout(true);
        split.setBackground(Theme.BORDER);
    }
    static JScrollPane scroll(Component c){
        JScrollPane s=new JScrollPane(c);s.setBorder(BorderFactory.createLineBorder(Theme.BORDER));s.getVerticalScrollBar().setUnitIncrement(16);return s;
    }
}
