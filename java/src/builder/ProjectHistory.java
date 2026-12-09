package builder;

import java.util.*;

/** Undo/redo for completed design gestures, not individual mouse motion. */
public final class ProjectHistory {
    private BuilderProject current;
    private final ArrayDeque<BuilderProject> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    public ProjectHistory(BuilderProject project){current=Objects.requireNonNull(project);}
    public BuilderProject current(){return current;}
    public boolean canUndo(){return !undo.isEmpty();}
    public boolean canRedo(){return !redo.isEmpty();}
    public void change(BuilderProject next){
        if(current.equals(next))return;
        push(undo,current);current=next;redo.clear();
    }
    public void undo(){if(canUndo()){push(redo,current);current=undo.removeLast();}}
    public void redo(){if(canRedo()){push(undo,current);current=redo.removeLast();}}
    private static void push(ArrayDeque<BuilderProject> q,BuilderProject p){if(q.size()==100)q.removeFirst();q.addLast(p);}
}
