package shared;

import javax.swing.*;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

/** Background execution for native instruments, without a worker process. */
public final class NativeToy {
    public final JFrame frame;
    public final JLabel status = new JLabel("Ready / Java native");
    private boolean busy, disposed;
    public NativeToy(String title) {
        frame = new JFrame(title);
        frame.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        frame.addWindowListener(new java.awt.event.WindowAdapter() {
            public void windowClosed(java.awt.event.WindowEvent e) { disposed = true; }
        });
    }
    public boolean ready() { return !busy && !disposed; }
    public <T> void use(String message, Callable<T> work, Consumer<T> display) {
        if (!ready()) return;
        busy = true; status.setText(message);
        new SwingWorker<T,Void>() {
            protected T doInBackground() throws Exception { return UsageTelemetry.job(frame,message,work); }
            protected void done() {
                busy = false;
                if (disposed) return;
                try { T value=get(); status.setText("Ready / Java native"); display.accept(value); }
                catch (Exception e) {
                    Throwable cause=e.getCause()==null?e:e.getCause();
                    status.setText("Error: "+cause.getMessage());
                    UsageTelemetry.reportFailure(frame,"native-result",cause);
                }
            }
        }.execute();
    }
}
