package shed;

import java.awt.Point;
import java.awt.Rectangle;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.*;

/**
 * The Explorer's right-click menu: New File, New Folder, Rename and Delete, each through Shed's own prompt.
 *
 * <p>A person and an agent use the same menu. While an agent has control, each change also needs the files
 * permission and must stay inside the approved project (no protected files such as .env), and the Explorer
 * reveals the result with the agent pointer on it, so the change is seen rather than silent.
 */
final class ExplorerFileActions {
    static final String MENU_NAME="explorer.context";
    private final Texteditor editor;
    private final FileTreePanel explorer;
    private final JTree tree;
    private final Supplier<File> selected;
    private final Supplier<File> root;

    ExplorerFileActions(Texteditor editor,FileTreePanel explorer){
        this.editor=editor;this.explorer=explorer;this.tree=explorer.tree();this.selected=explorer::selectedFile;this.root=explorer::rootFile;
    }

    JPopupMenu menu(){
        var menu=new JPopupMenu();menu.setName(MENU_NAME);
        var open=item(menu,"Open",AgentUiPermission.NAVIGATE,this::open);
        menu.addSeparator();
        item(menu,"New File…",AgentUiPermission.FILES,()->create(false));
        item(menu,"New Folder…",AgentUiPermission.FILES,()->create(true));
        var rename=item(menu,"Rename…",AgentUiPermission.FILES,this::rename);
        var delete=item(menu,"Delete…",AgentUiPermission.FILES,this::delete);
        menu.addPopupMenuListener(new javax.swing.event.PopupMenuListener(){
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e){
                File file=selected.get();boolean entry=file!=null&&!file.equals(root.get());
                open.setEnabled(file!=null&&file.isFile());rename.setEnabled(entry);delete.setEnabled(entry);
                editor.editorUiController.applyUiTheme(menu);editor.editorUiController.applyUiFont(menu);
            }
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e){}
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e){}
        });
        return menu;
    }

    private JMenuItem item(JPopupMenu menu,String label,AgentUiPermission permission,Runnable action){
        var item=new JMenuItem(label);item.setName("explorer.context."+AgentUiTargets.slug(label));
        item.putClientProperty(AgentUiTargets.PERMISSION,permission);
        // Run after the menu closes, so the prompt opens from a settled window.
        item.addActionListener(e->SwingUtilities.invokeLater(action));
        menu.add(item);return item;
    }

    /** The folder new entries go in: the selected folder, the selected file's folder, or the project root. */
    File baseFolder(){
        File file=selected.get();if(file==null)return root.get();
        return file.isDirectory()?file:file.getParentFile();
    }

    private void open(){File file=selected.get();if(file!=null&&file.isFile())explorer.open(file);}

    private void create(boolean folder){
        File base=baseFolder();if(base==null)return;
        String name=askName(folder?"New Folder":"New File",folder?"Create a folder in "+relative(base):"Create a file in "+relative(base),folder?"Create Folder":"Create File","",folder?"folder":"File.java");
        if(name==null)return;
        File target=new File(base,name);
        if(!guard(List.of(target.toPath())))return;
        try{
            if(target.exists()){editor.showMessage("Already exists: "+relative(target));return;}
            if(folder)editor.treeService.createDirectory(target);else editor.treeService.createFile(target);
            refreshAndReveal(target,folder?"Created folder "+relative(target):"Created "+relative(target));
            if(!folder)explorer.open(target);
        }catch(IOException failure){editor.showMessage((folder?"Could not create the folder: ":"Could not create the file: ")+failure.getMessage());}
    }

    private void rename(){
        File from=selected.get();if(from==null||from.equals(root.get()))return;
        String name=askName("Rename","Rename "+relative(from),"Rename",from.getName(),from.getName());
        if(name==null||name.equals(from.getName()))return;
        File to=new File(from.getParentFile(),name);
        if(!guard(List.of(from.toPath(),to.toPath())))return;
        if(to.exists()){editor.showMessage("Already exists: "+relative(to));return;}
        try{editor.treeService.rename(from,to);refreshAndReveal(to,"Renamed "+relative(from)+" to "+to.getName());}
        catch(IOException failure){editor.showMessage("Could not rename: "+failure.getMessage());}
    }

    private void delete(){
        File target=selected.get();if(target==null||target.equals(root.get()))return;
        if(!guard(List.of(target.toPath())))return;
        String critical=editor.treeGitController.validateTreeDeleteTarget(target);if(critical!=null){editor.showMessage(critical);return;}
        String[] children=target.isDirectory()?target.list():null;int count=children==null?0:children.length;
        var prompt=new AgentPrompt(editor,"explorer.delete","Delete","Delete "+relative(target)+"?","Delete",true)
            .detail(target.isDirectory()?(count==0?"Empty folder":"Folder with "+count+(count==1?" item":" items")+", all deleted"):"File")
            .note("Local History keeps earlier versions of files you edited in Shed.").consequential();
        boolean[] confirmed={false};
        prompt.onPrimary(()->{confirmed[0]=true;return null;});
        prompt.open(editor,440,220);
        if(!confirmed[0])return;
        if(!guard(List.of(target.toPath())))return;
        File parent=target.getParentFile();
        try{int removed=editor.treeService.deleteRecursively(target);refreshAndReveal(parent,"Deleted "+relative(target)+(removed>1?" ("+removed+" items)":""));}
        catch(IOException failure){editor.showMessage("Could not delete: "+failure.getMessage());}
    }

    /** A modal name prompt; null when cancelled. Names are single path segments. */
    private String askName(String title,String heading,String primary,String initial,String placeholder){
        var field=FlatWorkbenchControls.textField(placeholder);field.setName("explorer.name");field.setText(initial);
        int dot=initial.lastIndexOf('.');field.select(0,dot>0?dot:initial.length());
        String[] chosen={null};
        var prompt=new AgentPrompt(editor,"explorer."+AgentUiTargets.slug(title),title,heading,primary,true).body(field).focus(field);
        prompt.onPrimary(()->{String value=field.getText().strip();String problem=nameProblem(value);if(problem!=null)return problem;chosen[0]=value;return null;});
        prompt.open(editor,440,180);
        return chosen[0];
    }

    static String nameProblem(String value){
        if(value==null||value.isBlank())return "Enter a name.";
        if(value.equals(".")||value.equals("..")||value.contains("/")||value.contains("\\")||value.contains(File.pathSeparator)&&!File.pathSeparator.equals(":"))return "Use a single name without slashes.";
        if(value.codePoints().anyMatch(Character::isISOControl))return "Remove control characters from the name.";
        if(value.length()>255)return "Use a shorter name.";
        return null;
    }

    /** While an agent has control: files permission, inside the project, not a protected file, and no symlink escape. */
    private boolean guard(List<Path> paths){
        if(!editor.agentOwnsEditor())return true;
        Path project=editor.workspaceController.activeRoot();
        String denied=AgentWorkspaceEdits.deniedPaths(paths,project,editor.agentDelegation()::uiAllowed);
        if(denied==null)try{
            Path real=project.toRealPath();
            for(Path path:paths){Path parent=path.toAbsolutePath().normalize().getParent();if(parent==null||!parent.toRealPath().startsWith(real)){denied="That path is outside the project";break;}}
        }catch(IOException unavailable){denied="That folder is unavailable";}
        if(denied!=null){editor.showMessage(denied);return false;}
        return true;
    }

    private void refreshAndReveal(File file,String message){
        editor.showMessage(message);
        explorer.refreshExternalChanges();
        boolean agent=editor.agentOwnsEditor();String name=agent?editor.agentDelegation().lease.agent():null;
        explorer.reveal(file,row->{
            if(!agent||row==null)return;
            var presence=editor.agentPresence();
            presence.glideTo(tree,new Point((int)row.getCenterX(),(int)row.getCenterY()),name,UiMotion.enabled(tree),"writing");
        });
    }

    private String relative(File file){
        File base=root.get();if(base==null)return file.getName();
        try{Path rel=base.toPath().toAbsolutePath().normalize().relativize(file.toPath().toAbsolutePath().normalize());return rel.toString().isEmpty()?base.getName():rel.toString();}
        catch(IllegalArgumentException other){return file.getName();}
    }
}
