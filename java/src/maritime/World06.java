package maritime;

import java.awt.*;
import java.io.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import javax.swing.*;

/** World selection runs before Build03 or any game storage class initializes. */
final class World06 {
    static final String FORMAT="6-geography-1"; // Bump when the voxel scale changes.
    static final String META="world.properties";
    record World(Path directory,String name,Path source,String format,String created,boolean archived){
        public String toString(){return name+(!compatible()?"  ·  Older format":"")+(archived?"  ·  Archived":"");}
        boolean compatible(){return FORMAT.equals(format);}
    }
    static Path home(){
        String local=System.getenv("LOCALAPPDATA");
        return Path.of(System.getProperty("maritime.launcherHome",Path.of(local==null||local.isBlank()?System.getProperty("user.home"):local,"MaritimeAge","habitation").toString())).toAbsolutePath().normalize();
    }
    static Path appData(){return home().getParent();}
    static Path worlds(){return home().resolve("worlds");}
    static Path bundled()throws IOException{
        String value=System.getProperty("maritime.bundledRoot");
        return value==null?null:Path.of(value).toRealPath();
    }
    static FileChannel lockChannel()throws IOException{
        Files.createDirectories(home());
        return FileChannel.open(home().resolve("session.lock"),StandardOpenOption.CREATE,StandardOpenOption.WRITE);
    }
    static World read(Path dir)throws IOException{
        if(!Files.isDirectory(dir,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(dir))throw new IOException("Invalid world directory");
        Path file=dir.resolve(META);
        if(!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS))throw new IOException("Missing world metadata");
        Properties p=new Properties();
        try(var in=Files.newBufferedReader(file)){p.load(in);}
        if(FORMAT.equals(p.getProperty("format"))&&!Double.toString(Scale06.METRES_PER_CELL).equals(p.getProperty("metresPerCell")))throw new IOException("Missing or incompatible spatial scale: "+dir);
        try{return new World(dir,validName(p.getProperty("name")),Path.of(Objects.requireNonNull(p.getProperty("source"))).toAbsolutePath().normalize(),
            Objects.requireNonNull(p.getProperty("format")),Objects.requireNonNull(p.getProperty("created")),Boolean.parseBoolean(p.getProperty("archived","false")));}
        catch(RuntimeException ex){throw new IOException("Invalid world metadata: "+dir,ex);}
    }
    static String validName(String value){
        if(value==null||value.strip().isEmpty()||value.strip().length()>80||value.chars().anyMatch(Character::isISOControl))throw new IllegalArgumentException("Enter a name of 1–80 characters.");
        return value.strip();
    }
    static void write(World w)throws IOException{
        Properties p=new Properties();
        if(w.compatible())p.setProperty("metresPerCell",Double.toString(Scale06.METRES_PER_CELL));
        p.setProperty("name",w.name());p.setProperty("source",w.source().toString());p.setProperty("format",w.format());p.setProperty("created",w.created());p.setProperty("archived",Boolean.toString(w.archived()));
        Path tmp=Files.createTempFile(w.directory(),"metadata-",".tmp");
        try{
            try(var out=Files.newBufferedWriter(tmp)){p.store(out,"Maritime Age world");}
            try{Files.move(tmp,w.directory().resolve(META),StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
            catch(AtomicMoveNotSupportedException ex){Files.move(tmp,w.directory().resolve(META),StandardCopyOption.REPLACE_EXISTING);}
        }finally{Files.deleteIfExists(tmp);}
    }
    static Path checkedSource(Path source)throws IOException{
        Path root=source.toRealPath();
        if(!Files.isDirectory(root)||!Files.isReadable(root))throw new IOException("Choose a readable source folder.");
        Path own=appData().toAbsolutePath().normalize();
        if(Files.exists(own))own=own.toRealPath();
        if(root.startsWith(own))throw new IOException("Choose a folder outside Maritime Age's save storage.");
        Path fixed=bundled();
        if(fixed!=null&&!root.equals(fixed))throw new IOException("This playtest is restricted to its bundled materials.");
        return root;
    }
    static World create(String name,Path source)throws IOException{
        name=validName(name);source=checkedSource(source);Files.createDirectories(worlds());
        Path dir=Files.createDirectory(worlds().resolve(UUID.randomUUID().toString()));
        World w=new World(dir,name,source,FORMAT,Instant.now().toString(),false);
        try{write(w);return w;}catch(IOException ex){Files.deleteIfExists(dir);throw ex;}
    }
    static World duplicate(World w,String name)throws IOException{
        if(!w.compatible())throw new IOException("Only compatible worlds can be duplicated.");
        name=validName(name);
        Files.createDirectories(worlds());
        Path staging=home().resolve("copy-"+UUID.randomUUID()),target=worlds().resolve(UUID.randomUUID().toString());
        WorldCopy06.copy(w.directory(),staging);
        try{
            World draft=new World(staging,name,w.source(),w.format(),Instant.now().toString(),false);
            write(draft);
            try{Files.move(staging,target,StandardCopyOption.ATOMIC_MOVE);}
            catch(AtomicMoveNotSupportedException ex){Files.move(staging,target);}
            return new World(target,name,w.source(),w.format(),draft.created(),false);
        }finally{if(Files.exists(staging,LinkOption.NOFOLLOW_LINKS))WorldCopy06.remove(staging);}
    }
    static void duplicateDialog(World w,String name)throws Exception{
        // Keep Swing responsive while a large closed world is copied.
        JDialog progress=new JDialog((Frame)null,"Duplicating world",true);
        progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        var bar=new JProgressBar();bar.setIndeterminate(true);
        var content=HarborUI06.panel(new BorderLayout(8,8));content.setBorder(BorderFactory.createEmptyBorder(22,22,22,22));
        bar.setForeground(HarborUI06.AQUA);bar.setBackground(HarborUI06.LINE);bar.setBorderPainted(false);
        content.add(HarborUI06.label("Copying world saves. Source files are not copied.",15,HarborUI06.WHITE),BorderLayout.NORTH);content.add(bar,BorderLayout.CENTER);
        progress.setContentPane(content);progress.pack();progress.setLocationRelativeTo(null);
        var worker=new SwingWorker<World,Void>(){
            protected World doInBackground()throws Exception{return duplicate(w,name);}
            protected void done(){progress.dispose();}
        };
        worker.execute();progress.setVisible(true);worker.get();
    }
    static void delete(World w)throws IOException{
        Path collection=worlds().toRealPath();
        Path directory=w.directory().toAbsolutePath().normalize();
        if(!directory.getParent().equals(worlds())||Files.isSymbolicLink(directory)||
            !directory.toRealPath().equals(collection.resolve(directory.getFileName())))
            throw new IOException("Refusing to delete outside the world collection.");
        if(!read(directory).equals(w))throw new IOException("World changed; select it again.");
        Path target=directory.toRealPath();
        // Source folders can contain the app's excluded save tree, but must
        // never themselves be inside the world being removed.
        Path source=w.source();
        if(source.startsWith(directory)||source.startsWith(target)||
            (Files.exists(source)&&source.toRealPath().startsWith(target)))
            throw new IOException("Source folder is inside the world; deletion refused.");
        WorldCopy06.remove(target,target.resolve(META));
    }
    static void deleteDialog(Window owner,World w)throws Exception{
        var content=HarborUI06.panel(new BorderLayout(8,12));
        content.setBorder(BorderFactory.createEmptyBorder(22,22,22,22));
        content.add(HarborUI06.label("Deleting "+w.name()+"…",16,HarborUI06.WHITE),BorderLayout.NORTH);
        var bar=new JProgressBar();bar.setIndeterminate(true);bar.setForeground(HarborUI06.AQUA);
        bar.setBackground(HarborUI06.LINE);bar.setBorderPainted(false);content.add(bar,BorderLayout.CENTER);
        var progress=HarborUI06.dialog(owner,"Deleting world",content);
        progress.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        var worker=new SwingWorker<Void,Void>(){
            protected Void doInBackground()throws Exception{delete(w);return null;}
            protected void done(){progress.dispose();}
        };
        worker.execute();progress.setVisible(true);worker.get();
    }
    static World rename(World w,String name)throws IOException{
        World next=new World(w.directory(),validName(name),w.source(),w.format(),w.created(),w.archived());write(next);return next;
    }
    static World archive(World w,boolean archived)throws IOException{
        World next=new World(w.directory(),w.name(),w.source(),w.format(),w.created(),archived);write(next);return next;
    }
    static java.util.List<World> list(java.util.List<String> errors)throws IOException{
        Files.createDirectories(worlds());var result=new ArrayList<World>();
        try(var stream=Files.list(worlds())){
            for(Path dir:stream.filter(p->Files.isDirectory(p,LinkOption.NOFOLLOW_LINKS)).toList()){
                try{result.add(read(dir));}catch(IOException ex){errors.add(dir.getFileName()+": "+ex.getMessage());}
            }
        }
        result.sort(Comparator.comparing(World::archived).thenComparing(World::name,String.CASE_INSENSITIVE_ORDER));return result;
    }
    static void configure(World w)throws IOException{
        if(w.archived()||!w.compatible())throw new IOException("This world cannot be opened in this build.");
        Path root=checkedSource(w.source());
        if(!root.equals(w.source()))throw new IOException("The original source path has changed.");
        System.setProperty("maritime.root",root.toString());
        System.setProperty("maritime.data",w.directory().toString());
        System.setProperty("maritime.excludeRoot",appData().toString());
    }
    static World choose()throws Exception{
        World[] result={null};
        SwingUtilities.invokeAndWait(()->result[0]=dialog());
        return result[0];
    }
    static void error(Component parent,Throwable ex){HarborUI06.alert(parent==null?null:SwingUtilities.getWindowAncestor(parent),"Maritime Age",String.valueOf(ex.getMessage()));}
    static World dialog(){
        var page=HarborUI06.panel(new BorderLayout(18,18));
        page.setBorder(BorderFactory.createEmptyBorder(28,32,24,32));
        var heading=HarborUI06.panel(new BorderLayout());
        heading.setLayout(new BoxLayout(heading,BoxLayout.Y_AXIS));
        heading.add(HarborUI06.label("MARITIME AGE   /   HABITATION",15,HarborUI06.AQUA));heading.add(Box.createVerticalStrut(10));
        heading.add(HarborUI06.label("Choose your world",34,HarborUI06.WHITE));heading.add(Box.createVerticalStrut(4));
        heading.add(HarborUI06.label("Sail the living filesystem.",16,HarborUI06.MUTED));
        page.add(heading,BorderLayout.NORTH);

        var model=new DefaultListModel<World>();var list=new JList<World>(model);HarborUI06.list(list);
        var left=HarborUI06.card(new BorderLayout(10,12));
        left.add(HarborUI06.label("YOUR WORLDS",14,HarborUI06.AQUA),BorderLayout.NORTH);
        var listScroll=HarborUI06.scroll(list);listScroll.setHorizontalScrollBarPolicy(ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);left.add(listScroll,BorderLayout.CENTER);
        var delete=HarborUI06.button("Delete world",false);left.add(delete,BorderLayout.SOUTH);
        left.setPreferredSize(new Dimension(345,420));

        var right=HarborUI06.card(new BorderLayout(8,14));
        var details=HarborUI06.note("");details.setRows(3);
        var selection=HarborUI06.panel(new BorderLayout(4,8));selection.setBackground(HarborUI06.PANEL);
        var title=HarborUI06.label("World details",25,HarborUI06.WHITE);
        selection.add(title,BorderLayout.NORTH);selection.add(details,BorderLayout.CENTER);
        var actions=HarborUI06.panel(new GridLayout(2,2,8,8));actions.setBackground(HarborUI06.PANEL);
        var play=HarborUI06.button("Enter world",true);var rename=HarborUI06.button("Rename",false);
        var archive=HarborUI06.button("Archive / restore",false);var duplicate=HarborUI06.button("Duplicate",false);
        actions.add(play);actions.add(rename);actions.add(duplicate);actions.add(archive);
        selection.add(actions,BorderLayout.SOUTH);right.add(selection,BorderLayout.NORTH);

        var create=HarborUI06.panel(new BorderLayout(6,8));create.setBackground(HarborUI06.PANEL);
        var form=HarborUI06.panel(new GridBagLayout());form.setBackground(HarborUI06.PANEL);
        var constraints=new GridBagConstraints();constraints.gridx=0;constraints.gridy=GridBagConstraints.RELATIVE;constraints.weightx=1;constraints.fill=GridBagConstraints.HORIZONTAL;constraints.insets=new Insets(2,0,2,0);
        form.add(HarborUI06.label("CREATE A WORLD",14,HarborUI06.AQUA),constraints);
        form.add(HarborUI06.label("World name",13,HarborUI06.MUTED),constraints);
        var name=HarborUI06.field("New world");form.add(name,constraints);
        form.add(HarborUI06.label("Source folder",13,HarborUI06.MUTED),constraints);
        var source=HarborUI06.field(System.getProperty("maritime.root",System.getProperty("user.home")));
        try{Path fixed=bundled();if(fixed!=null){source.setText(fixed.toString());source.setEditable(false);}}
        catch(IOException ex){source.setText("");}
        var sourceRow=HarborUI06.panel(new BorderLayout(8,0));sourceRow.setBackground(HarborUI06.PANEL);
        var browse=HarborUI06.button("Browse",false);browse.setEnabled(source.isEditable());
        sourceRow.add(source,BorderLayout.CENTER);sourceRow.add(browse,BorderLayout.EAST);form.add(sourceRow,constraints);
        create.add(form,BorderLayout.NORTH);
        var explanation=HarborUI06.note("Original files are read directly, never copied into the world. Generated matter is stored locally. Changed or missing files affect the world when you reopen it.");
        explanation.setRows(3);create.add(explanation,BorderLayout.CENTER);
        var start=HarborUI06.button("Create and survey",true);create.add(start,BorderLayout.SOUTH);
        right.add(create,BorderLayout.CENTER);
        var columns=HarborUI06.panel(new BorderLayout(16,0));columns.add(left,BorderLayout.WEST);columns.add(right,BorderLayout.CENTER);page.add(columns,BorderLayout.CENTER);
        var footer=HarborUI06.panel(new BorderLayout(12,0));var status=HarborUI06.label("",13,HarborUI06.GOLD);var exit=HarborUI06.button("Exit",false);
        footer.add(status,BorderLayout.CENTER);footer.add(exit,BorderLayout.EAST);page.add(footer,BorderLayout.SOUTH);
        page.setPreferredSize(new Dimension(1120,760));
        var dialog=HarborUI06.dialog(null,"Maritime Age | Habitation",page);dialog.setMinimumSize(new Dimension(930,760));dialog.setResizable(true);
        World[] result={null};
        Runnable refresh=()->{
            var errors=new ArrayList<String>();
            try{model.clear();for(World w:list(errors))model.addElement(w);
                status.setText(errors.isEmpty()?"":errors.size()+" unreadable world entries left untouched.");
                if(!model.isEmpty())list.setSelectedIndex(0);
            }catch(IOException ex){status.setText(ex.getMessage());}
        };
        Runnable describe=()->{
            World w=list.getSelectedValue();
            title.setText(w==null?"Begin a new voyage":w.name());
            details.setText(w==null?"Select a world, or create one from a source folder.":("Source: "+w.source()+"\n\n"+(w.archived()?"Archived":!w.compatible()?"Older format (preserved)":Files.isRegularFile(w.directory().resolve("current"))?"Saved world":Files.isRegularFile(w.directory().resolve("catalogue.bin"))?"Survey complete":"Not yet surveyed")));
            play.setEnabled(w!=null&&w.compatible()&&!w.archived());rename.setEnabled(w!=null);archive.setEnabled(w!=null);duplicate.setEnabled(w!=null&&w.compatible());delete.setEnabled(w!=null);
        };
        list.addListSelectionListener(e->describe.run());
        play.addActionListener(e->{try{var w=list.getSelectedValue();if(w==null)return;configure(w);result[0]=w;dialog.dispose();}catch(Exception ex){status.setText(ex.getMessage());}});
        start.addActionListener(e->{try{var w=create(name.getText(),Path.of(source.getText()));configure(w);result[0]=w;dialog.dispose();}catch(Exception ex){status.setText(ex.getMessage());}});
        browse.addActionListener(e->{
            var chosen=chooseFolder(dialog,source.getText());if(chosen!=null)source.setText(chosen.toString());
        });
        rename.addActionListener(e->{try{var w=list.getSelectedValue();if(w==null)return;String n=HarborUI06.prompt(dialog,"Rename world","World name",w.name());if(n!=null){rename(w,n);refresh.run();}}catch(Exception ex){status.setText(ex.getMessage());}});
        duplicate.addActionListener(e->{try{var w=list.getSelectedValue();if(w==null)return;String n=HarborUI06.prompt(dialog,"Duplicate world","Name of independent copy",w.name()+" copy");if(n!=null){duplicateDialog(w,n);refresh.run();}}catch(Exception ex){status.setText(ex.getMessage());}});
        archive.addActionListener(e->{try{var w=list.getSelectedValue();if(w!=null&&HarborUI06.confirm(dialog,"World archive",w.archived()?"Restore this world?":"Archive this world? No files will be deleted.",w.archived()?"Restore":"Archive")){archive(w,!w.archived());refresh.run();}}catch(Exception ex){status.setText(ex.getMessage());}});
        delete.addActionListener(e->{
            var w=list.getSelectedValue();if(w==null)return;
            if(!HarborUI06.confirm(dialog,"Delete world","Permanently delete \""+w.name()+"\"?\nAll world data will be lost.\nOriginal source files will not be deleted.","Delete world"))return;
            try{deleteDialog(dialog,w);refresh.run();status.setText("Deleted "+w.name()+".");}
            catch(Exception ex){refresh.run();Throwable cause=ex.getCause()==null?ex:ex.getCause();status.setText("Deletion failed: "+cause.getMessage());HarborUI06.alert(dialog,"Deletion failed",String.valueOf(cause.getMessage()));}
        });
        exit.addActionListener(e->dialog.dispose());
        refresh.run();describe.run();dialog.setVisible(true);return result[0];
    }
    static Path chooseFolder(Window owner,String initial){
        var panel=HarborUI06.panel(new BorderLayout(12,12));panel.setBorder(BorderFactory.createEmptyBorder(22,22,22,22));
        var path=HarborUI06.field(initial);var model=new DefaultListModel<Path>();var dirs=new JList<Path>(model);HarborUI06.list(dirs);
        var up=HarborUI06.button("Parent",false);var open=HarborUI06.button("Open folder",false);var select=HarborUI06.button("Use this folder",true);
        var top=HarborUI06.panel(new BorderLayout(8,0));top.add(path,BorderLayout.CENTER);top.add(up,BorderLayout.EAST);panel.add(top,BorderLayout.NORTH);
        panel.add(HarborUI06.scroll(dirs),BorderLayout.CENTER);
        var bottom=HarborUI06.panel(new FlowLayout(FlowLayout.RIGHT,8,0));bottom.add(open);bottom.add(select);panel.add(bottom,BorderLayout.SOUTH);
        panel.setPreferredSize(new Dimension(720,500));var d=HarborUI06.dialog(owner,"Choose material source",panel);
        Path[] current={null},answer={null};
        Runnable refresh=()->{try{
            var p=Path.of(path.getText()).toRealPath();if(!Files.isDirectory(p))return;
            current[0]=p;path.setText(p.toString());model.clear();
            try(var stream=Files.list(p)){for(Path entry:stream.filter(x->Files.isDirectory(x,LinkOption.NOFOLLOW_LINKS)).sorted().toList())model.addElement(entry);}
        }catch(Exception ex){model.clear();current[0]=null;}};
        path.addActionListener(e->refresh.run());
        up.addActionListener(e->{if(current[0]!=null&&current[0].getParent()!=null){path.setText(current[0].getParent().toString());refresh.run();}else{model.clear();for(Path root:FileSystems.getDefault().getRootDirectories())model.addElement(root);}});
        Runnable enter=()->{if(dirs.getSelectedValue()!=null){path.setText(dirs.getSelectedValue().toString());refresh.run();}};
        open.addActionListener(e->enter.run());dirs.addMouseListener(new java.awt.event.MouseAdapter(){public void mouseClicked(java.awt.event.MouseEvent e){if(e.getClickCount()==2)enter.run();}});
        select.addActionListener(e->{try{answer[0]=checkedSource(Path.of(path.getText()));d.dispose();}catch(Exception ex){path.setToolTipText(ex.getMessage());path.setBorder(BorderFactory.createLineBorder(HarborUI06.GOLD));}});
        refresh.run();d.setVisible(true);return answer[0];
    }
}
