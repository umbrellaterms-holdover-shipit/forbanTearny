package toys;

import shared.PythonToy;
import javax.swing.*;
import java.awt.*;
import java.util.Map;

public final class IpcPlayground {
    public static void main(String[] args){SwingUtilities.invokeLater(IpcPlayground::show);}
    public static void show(){
        shared.Theme.install();
        PythonToy toy=new PythonToy("FileChannel Playground","ipc");
        JTextField message=new JTextField("Hello, little machine.",35);
        JTextArea trace=new JTextArea(14,65);trace.setEditable(false);trace.setFont(new Font(Font.MONOSPACED,Font.PLAIN,13));
        JButton send=new JButton("Round trip");
        send.addActionListener(e->{
            String text=message.getText();
            toy.use("Passing bytes through a temporary FileChannel...",()->toy.worker().call("toy","roundtrip",text),v->{
                Map<?,?> m=(Map<?,?>)v;
                trace.setText("Empty queue      "+m.get("before")+"\nPublished        "+m.get("published")+
                    "\nClaimed          "+m.get("claimed")+"\nAcknowledged     "+m.get("after")+
                    "\n\nReceived ("+m.get("bytes")+" bytes):\n"+m.get("received"));
            });
        });
        JPanel top=new JPanel(new BorderLayout());top.add(toy.connectionBar(),BorderLayout.NORTH);
        JPanel row=new JPanel(new FlowLayout(FlowLayout.LEFT));row.add(message);row.add(send);top.add(row,BorderLayout.SOUTH);
        toy.frame.add(top,BorderLayout.NORTH);toy.frame.add(new JScrollPane(trace),BorderLayout.CENTER);toy.frame.add(toy.status,BorderLayout.SOUTH);
        shared.Theme.frame(toy.frame,"FileChannel / transport","Watch a message move through a bounded local queue.");
        toy.frame.pack();toy.frame.setLocationByPlatform(true);toy.frame.setVisible(true);
    }
}
