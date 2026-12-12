package shed;

import java.awt.*;
import java.awt.event.*;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import javax.swing.*;
import javax.swing.text.*;

/** Adapts existing workbench owners to the semantic interaction engine. */
final class AgentWorkbenchUi implements AgentUiSession.Host,AutoCloseable {
    private static final String OWNER="shed.agent.workbench";
    private static final Map<String,String> PALETTE=Map.ofEntries(
        Map.entry("open file","files.open"),Map.entry("files","files.open"),Map.entry("buffers","buffers.open"),Map.entry("tree toggle","explorer.toggle"),Map.entry("outline-sidebar","outline.toggle"),
        Map.entry("bn","tabs.next"),Map.entry("bp","tabs.previous"),Map.entry("back","navigation.back"),Map.entry("forward","navigation.forward"),Map.entry("write","source.save"),Map.entry("bdelete","tabs.close"),
        Map.entry("s","pane.split.horizontal"),Map.entry("vs","pane.split.vertical"),Map.entry("settings","settings.open"),Map.entry("theme list","themes.open"),Map.entry("focus toggle","focus.toggle"),
        Map.entry("problems","panel.problems"),Map.entry("terminal new","terminal.new"),Map.entry("density compact","density.compact"),Map.entry("density default","density.default"),Map.entry("density comfortable","density.comfortable"));
    static boolean paletteAllowed(String command){return PALETTE.containsKey(command);}
    static String paletteCommand(Texteditor editor,String command){
        if(!(editor.getRootPane().getClientProperty(OWNER) instanceof AgentWorkbenchUi ui)||!ui.current()||!PALETTE.containsKey(command))throw fail(WorkspaceApiException.Code.UNSUPPORTED);
        var target=ui.targets().stream().filter(t->t.id().equals("action/"+PALETTE.get(command))).findFirst().orElseThrow(()->fail(WorkspaceApiException.Code.UNSUPPORTED));
        if(!ui.permitted(target.permission()))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);ui.check(target,"action");ui.invoke(target,"");return "Agent workbench action requested";
    }
    private final Texteditor editor;
    private final Path root;
    private final long generation;
    private final BooleanSupplier live;
    private final AgentUiSession session;
    private final AgentUiPresentation presence;
    private AgentUiPermission dialogPermission=AgentUiPermission.TOOLS;
    private final Map<JDialog,AgentUiPermission> dialogPermissions=new WeakHashMap<>();
    static void retire(Texteditor editor){if(editor.getRootPane().getClientProperty(OWNER) instanceof AgentWorkbenchUi ui)ui.close();}
    boolean disposed(){return closed;}
    private boolean closed;
    private final Set<Window> previousWindows=Collections.newSetFromMap(new WeakHashMap<>());
    private AgentChangeTour tour;
    private Integer desiredCaret;
    private String activeAgent="Agent";
    private Map<Path,Path> checkedPaths=Map.of();
    void checkedPaths(Map<Path,Path> value){checkedPaths=value;}
    private final Set<FileBuffer> created=Collections.newSetFromMap(new IdentityHashMap<>());
    private final AgentPolicy sourcePolicy=projectPolicy();
    static AgentPolicy projectPolicy(){return new AgentPolicy(Set.of(AgentPolicy.Capability.READ,AgentPolicy.Capability.PROPOSE,AgentPolicy.Capability.APPLY),List.of("README.md","**/README.md"),List.of(".env","**/*.env","**/*.env.*","**/.ssh/**",".hg","**/.hg/**",".svn","**/.svn/**"),true);}

    AgentWorkbenchUi(Texteditor editor,BooleanSupplier live,AgentUiPresentation presence){this.editor=editor;this.live=live;this.presence=presence;root=editor.workspaceController.activeRoot();generation=editor.workspaceRoots.generation();session=new AgentUiSession(this,presence);previousWindows.addAll(Arrays.asList(Window.getWindows()));editor.getRootPane().putClientProperty(OWNER,this);}
    Map<String,Object> state(int offset){return session.state(offset);}
    Map<String,Object> inspect(String id,int offset){return session.inspect(id,offset);}
    CompletableFuture<Map<String,Object>> execute(AgentUiRequest request,BooleanSupplier connected){return session.execute(request,connected);}
    public void completed(String operation,String target){editor.agentDelegation().uiCompleted(operation);}
    public boolean current(){return !closed&&live.getAsBoolean()&&editor.isDisplayable()&&Objects.equals(root,editor.workspaceController.activeRoot())&&generation==editor.workspaceRoots.generation();}
    public boolean permitted(AgentUiPermission permission){return editor.agentDelegation().uiAllowed(permission);}
    public boolean motion(){return UiMotion.enabled(editor.writingArea);}
    public JRootPane root(){return editor.getRootPane();}
    public String contextKey(){var key=new StringBuilder().append(generation).append(':').append(editor.getActivePane()==null?"none":editor.getActivePane().observationId());for(var pane:editor.editorPanes)if(!pane.isDisposed()&&pane.getBuffer()!=null)key.append(pane.observationId()).append(':').append(editor.agentDocumentIdentity(pane.getBuffer())).append(':').append(pane.getBuffer().documentRevision());return key.toString();}
    private boolean allowed(FileBuffer buffer){
        if(buffer==null)return false;if(buffer.getFile()==null)return created.contains(buffer)||buffer.getContent().isEmpty();
        Path original=buffer.getFile().toPath().toAbsolutePath().normalize();Path path=checkedPaths.get(original);if(root==null||path==null||!path.startsWith(root))return false;
        try{sourcePolicy.checkPath(root.relativize(path),AgentPolicy.Capability.READ);return true;}catch(WorkspaceApiException denied){return false;}
    }
    private EditorPane pane(JComponent component){for(var pane:editor.editorPanes)if(!pane.isDisposed()&&pane.getTextArea()==component)return pane;return null;}
    public void check(AgentUiTarget target,String kind){
        if(Set.of("action/tabs.next","action/tabs.previous","action/navigation.back","action/navigation.forward").contains(target.id())&&!editor.buffers.stream().allMatch(this::allowed))throw fail(WorkspaceApiException.Code.PROJECT_UNAUTHORIZED);
        if(target.id().startsWith("completion/")||target.id().startsWith("action/completion."))checkActiveSource(target.id().equals("action/completion.accept"));
        if(target.id().startsWith("action/")&&Set.of("find.open","find.next","find.previous","replace.open","line.open","symbols.open","source.undo","source.redo","preview.open").contains(target.id().substring(7)))checkActiveSource(false);
        if(target.component() instanceof JMenuItem item&&Set.of("Find…","Replace…","Undo","Redo","Save","Save As…").contains(item.getText()))checkActiveSource(false);
        if(target.component() instanceof JMenuItem item&&Set.of("Rename Symbol…","Format Document","Code Actions…").contains(item.getText()))checkActiveSource(true);
        var pane=pane(target.component());if(pane!=null){if(!allowed(pane.getBuffer())||pane.getBuffer().isLargeFile()||pane.getTerminalPane()!=null)throw fail(WorkspaceApiException.Code.PROJECT_UNAUTHORIZED);
            if(kind.equals("paste")&&!permitted(AgentUiPermission.EDIT))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);
        }
    }
    public void validate(AgentUiTarget target,AgentUiRequest request){
        activeAgent=request.agent();
        var c=target.component();if(pane(c)!=null&&request.kind().equals("text")&&Set.of("set","insert","delete").contains(request.args().get("mode"))&&!permitted(AgentUiPermission.EDIT))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);
        int index=request.args().containsKey("index")?(int)AgentUiRequest.integer(request.args(),"index"):-1;
        if(c instanceof JTree tree){int row=index>=0?index:tree.getMinSelectionRow();
            Object selected=row>=0&&row<tree.getRowCount()?tree.getPathForRow(row).getLastPathComponent():null;if(selected instanceof FileTreeModel.Node node){Path path=node.file().toPath().toAbsolutePath().normalize();Path checked=checkedPaths.get(path);if(checked==null||!checked.startsWith(root))throw fail(WorkspaceApiException.Code.PROJECT_UNAUTHORIZED);sourcePolicy.checkPath(root.relativize(checked),AgentPolicy.Capability.READ);}
        }
        if(c instanceof JComboBox<?> combo&&index>=0&&index<combo.getItemCount()){
            String value=String.valueOf(combo.getItemAt(index));if(value.startsWith("/")||value.matches("[A-Za-z]:.*")){Path path=Path.of(value).toAbsolutePath().normalize();if(!path.startsWith(root))throw fail(WorkspaceApiException.Code.PROJECT_UNAUTHORIZED);}
        }
        if(c instanceof JList<?> list&&index>=0&&index<list.getModel().getSize()){
            Object value=list.getModel().getElementAt(index);if(value instanceof WorkspaceTextSearchService.Match match){Path file=Path.of(match.filePath()).toAbsolutePath().normalize();if(!file.startsWith(root))throw fail(WorkspaceApiException.Code.PROJECT_UNAUTHORIZED);sourcePolicy.checkPath(root.relativize(file),AgentPolicy.Capability.READ);}
        }
        if(tour!=null){var prior=tour;tour=null;prior.close();}editor.toolWindowHost.retireAgentPresentation();
    }
    public void edit(AgentUiTarget target,int start,int end,String text)throws BadLocationException{
        var pane=pane(target.component());
        if(pane==null){AgentUiSession.Host.super.edit(target,start,end,text);return;}
        if(!permitted(AgentUiPermission.EDIT)||!allowed(pane.getBuffer()))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);
        var buffer=pane.getBuffer();if(buffer.getFile()!=null)sourcePolicy.checkPath(root.relativize(checkedPaths.get(buffer.getFile().toPath().toAbsolutePath().normalize())),AgentPolicy.Capability.APPLY);
        if(buffer.getDocument()!=pane.getTextArea().getDocument()||buffer.isLargeFile())throw fail(WorkspaceApiException.Code.CONTEXT_CHANGED);
        String before=buffer.getContent();if(before.length()>EditorControl.MAX_DOCUMENT||start<0||end<start||end>before.length()||!GraphemeBoundary.isBoundary(before,start)||!GraphemeBoundary.isBoundary(before,end))throw fail(WorkspaceApiException.Code.INVALID_OFFSET);
        String after=before.substring(0,start)+text+before.substring(end);if(after.length()>EditorControl.MAX_DOCUMENT)throw fail(WorkspaceApiException.Code.LIMIT_EXCEEDED);
        if(tour!=null){tour.close();tour=null;}
        var area=pane.getTextArea();var viewport=pane.getScrollPane().getViewport();Point position=viewport.getViewPosition();int caret=area.getCaretPosition();
        try(var transaction=buffer.beginTextTransaction()){transaction.replace(after);transaction.commit();}
        area.setCaretPosition(Math.min(caret,after.length()));viewport.setViewPosition(position);
        int finalCaret=desiredCaret==null?start+text.length():desiredCaret;
        var refined=AgentChangePlayback.refine(after,new AgentChangePlayback.Edit(new AgentEditPresentation.Range(start,start+text.length()),before.substring(start,end)));
        var range=refined.range();
        if(after.length()<=65536){
            long revision=buffer.documentRevision();
            tour=new AgentChangeTour(area,pane.agentPresentation(),List.of(range),after,activeAgent,
                ()->current()&&!pane.isDisposed()&&pane.getBuffer()==buffer&&buffer.documentRevision()==revision,
                ()->{},()->{tour=null;if(!pane.isDisposed()&&pane.getBuffer()==buffer&&buffer.documentRevision()==revision){var finalPosition=viewport.getViewPosition();area.setCaretPosition(finalCaret);viewport.setViewPosition(finalPosition);}},List.of(refined)).exclusive();tour.start();
        }else {pane.agentPresentation().showApplied(start,start+text.length());pane.agentPresentation().setAgentName(activeAgent);}
    }
    public boolean presenting(AgentUiTarget target) {return tour!=null&&tour.running();
    }
    public void activity(AgentUiTarget target,String kind,int start,int end,String agent){
        var pane=pane(target.component());if(pane==null)return;
        if(kind.equals("reading"))pane.agentPresentation().showReading(start,end,agent);
        else if(tour==null){pane.agentPresentation().showApplied(start,end);pane.agentPresentation().setAgentName(agent);}
    }
    public void invoke(AgentUiTarget target,String value){
        dialogPermission=target.permission();
        if(target.component() instanceof JMenuItem item){
            if(item.getText().equals("Command Palette…")){for(var cap:List.of(AgentUiPermission.TOOLS,AgentUiPermission.EDIT,AgentUiPermission.FILES,AgentUiPermission.VCS,AgentUiPermission.APPEARANCE))if(!permitted(cap))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);}
            if(Set.of("Find File…","Open File…").contains(item.getText())){editor.showMessage(editor.treeGitController.showAgentFileFinder(root,this::current));return;}
            if(Set.of("Switch Buffer…","Next Buffer","Previous Buffer","Go Back","Go Forward").contains(item.getText())&&!editor.buffers.stream().allMatch(this::allowed))throw fail(WorkspaceApiException.Code.PROJECT_UNAUTHORIZED);
            if(item.getParent() instanceof JPopupMenu popup&&popup.getInvoker() instanceof JTextComponent field&&pane(field)!=null&&Set.of("Copy","Cut","Paste").contains(item.getText())){
                session.clipboard(new AgentUiTarget("editor.context", "Editor",field,AgentUiPermission.NAVIGATE,null),item.getText().toLowerCase(Locale.ROOT));MenuSelectionManager.defaultManager().clearSelectedPath();return;
            }
            if(item.getText().equals("Save")||item.getText().equals("Save As…")){save("",item.getText().equals("Save As…"));return;}
            if(item.getText().equals("Undo")||item.getText().equals("Redo")){checkActiveSource(true);editor.inputController.performAgentMenuAction(item.getText().equals("Undo")?PlainKeymap.Action.UNDO:PlainKeymap.Action.REDO);return;}
        }
        if(target.component() instanceof JMenu menu){if(menu.isPopupMenuVisible()){MenuSelectionManager.defaultManager().clearSelectedPath();menu.setPopupMenuVisible(false);}else menu.doClick(0);return;}
        AgentUiSession.Host.super.invoke(target,value);if(target.component() instanceof JMenuItem)MenuSelectionManager.defaultManager().clearSelectedPath();
    }
    public boolean personAnswering(){
        for(Window window:Window.getWindows())if(window instanceof JDialog dialog&&dialog.isShowing()&&dialog.isModal()&&owned(dialog)&&PersonConfirmation.isPersonOnly(dialog))return true;
        return false;
    }
    public List<AgentUiTarget> targets(){
        var targets=new ArrayList<AgentUiTarget>();
        // only windows owned by this workbench; consent and OS file choosers are never agent targets
        // While the person answers a modal confirmation of theirs, agents get nothing to act on.
        for(Window window:Window.getWindows())if(window instanceof JDialog dialog&&dialog.isShowing()&&dialog.isModal()&&owned(dialog)&&PersonConfirmation.isPersonOnly(dialog))return List.of();
        JDialog activeModal=null;for(Window window:Window.getWindows())if(window instanceof JDialog dialog&&dialog.isShowing()&&dialog.isModal()&&owned(dialog)&&!Objects.toString(dialog.getName(),"").startsWith("agent.approval"))activeModal=dialog;
        for(Window window:Window.getWindows())if(window instanceof JDialog dialog&&dialog.isShowing()&&owned(dialog)&&(activeModal==null||dialog==activeModal)&&!Objects.toString(dialog.getName(),"").startsWith("agent.approval")&&!PersonConfirmation.isPersonOnly(dialog)){
            if(editor.inlineFindBar.ownsFindWindow(dialog)||containsFileChooser(dialog))continue;
            if(dialog instanceof OutlineDialog outline){
                AgentUiTargets.collect(outline.getRootPane(),"outline",AgentUiPermission.NAVIGATE,targets);
                add(targets,"outline.reveal","Reveal outline symbol",AgentUiPermission.NAVIGATE,v->outline.revealAgent());
            }else if(editor.toolWindowHost.ownsSourceControlPopup(dialog)){
                AgentUiTargets.collect(dialog.getRootPane(),"tool.git",AgentUiPermission.VCS,targets);
            }else{
                AgentUiPermission permission=dialogPermissions.computeIfAbsent(dialog,d->d instanceof SettingsEditorDialog||d instanceof SettingsInspectorDialog||d instanceof KeymapInspectorDialog||d.getTitle().toLowerCase(Locale.ROOT).contains("theme")?AgentUiPermission.APPEARANCE:dialogPermission);
                AgentUiTargets.collect(dialog.getRootPane(),"dialog."+AgentUiTargets.slug(dialog.getName()==null?dialog.getTitle():dialog.getName()),permission,targets);
            }
            targets.add(new AgentUiTarget("dialog.dismiss","Dismiss dialog",dialog.getRootPane(),AgentUiPermission.NAVIGATE,value->dialog.dispatchEvent(new WindowEvent(dialog,WindowEvent.WINDOW_CLOSING))));
            // A modal window that is not the person's (a file finder, Language Services) keeps the agent's own actions
            // listed, so a running action can still be read back and the next one started.
            if(dialog.isModal()){actions(targets);return unique(targets);}
        }
        for (MenuElement element : MenuSelectionManager.defaultManager().getSelectedPath()) {
            if (!(element instanceof JPopupMenu popup) || !popup.isShowing() || popup.getInvoker() == null) continue;
            Window owner = SwingUtilities.getWindowAncestor(popup.getInvoker());
            if (editor.toolWindowHost.ownsSourceControlPopup(owner)) {
                AgentUiTargets.collect(popup, "popup", AgentUiPermission.VCS, targets);
            } else if (owner == editor) {
                AgentUiTargets.collect(popup, "popup", AgentUiPermission.NAVIGATE, targets);
            }
        }
        AgentUiTargets.collect(editor.getJMenuBar(),"menu",AgentUiPermission.NAVIGATE,targets);
        editor.inlineFindBar.ensureControls();
        AgentUiTargets.collect(editor.inlineFindBar,"find",AgentUiPermission.NAVIGATE,targets);
        if(editor.fileExplorer!=null)AgentUiTargets.collect(editor.fileExplorer,"explorer",AgentUiPermission.NAVIGATE,targets);
        if(editor.completionPopup!=null&&editor.completionPopup.isVisible()&&allowed(editor.getCurrentBuffer()))AgentUiTargets.collect(editor.completionPopup,"completion",AgentUiPermission.EDIT,targets);
        if(editor.buffers.stream().allMatch(this::allowed))AgentUiTargets.collect(editor.openEditorsBar,"tabs",AgentUiPermission.NAVIGATE,targets);
        for(int i=0;i<editor.editorPanes.size();i++){
            var pane=editor.editorPanes.get(i);if(pane.isDisposed())continue;
            if(pane.getTerminalPane()!=null){if(!permitted(AgentUiPermission.TOOLS)||!checkedPaths.containsKey(pane.getTerminalPane().getWorkingDirectory().toPath().toAbsolutePath().normalize()))continue;}else if(!allowed(pane.getBuffer()))continue;
            String id="pane/"+pane.observationId();
            if(pane.getTerminalPane()==null){var area=pane.getTextArea();area.putClientProperty("shed.agent.source",true);targets.add(new AgentUiTarget(id,"Source editor",area,AgentUiPermission.NAVIGATE,null));
                if(pane==editor.getActivePane())targets.add(new AgentUiTarget("editor.active","Active editor",area,AgentUiPermission.NAVIGATE,null));
                targets.add(new AgentUiTarget(id+"/scrollbar.vertical","Vertical scrollbar",pane.getScrollPane().getVerticalScrollBar(),AgentUiPermission.NAVIGATE,null));
                targets.add(new AgentUiTarget(id+"/scrollbar.horizontal","Horizontal scrollbar",pane.getScrollPane().getHorizontalScrollBar(),AgentUiPermission.NAVIGATE,null));}
            if(pane.getTerminalPane()!=null)targets.add(new AgentUiTarget(id+"/terminal","Terminal",pane.getTerminalPane().getInputComponent(),AgentUiPermission.TOOLS,null));
            if(pane.getComponent() instanceof JComponent component)AgentUiTargets.collect(component,id+"/surface",pane.getTerminalPane()==null?AgentUiPermission.NAVIGATE:AgentUiPermission.TOOLS,targets);
            targets.add(new AgentUiTarget(id+"/focus","Select editor pane",(JComponent)pane.getComponent(),AgentUiPermission.NAVIGATE,v->editor.activateEditorPane(pane)));
        }
        if(editor.workbenchDocks!=null){targets.add(new AgentUiTarget("layout/right","Right sidebar divider",editor.workbenchDocks,AgentUiPermission.NAVIGATE,null));targets.add(new AgentUiTarget("layout/bottom","Bottom divider",editor.workbenchDocks.bottomSplit(),AgentUiPermission.NAVIGATE,null));}
        if(editor.explorerSidebar!=null)targets.add(new AgentUiTarget("layout/explorer","Explorer divider",editor.explorerSidebar,AgentUiPermission.NAVIGATE,null));
        for(var entry:editor.toolWindowHost.agentSurfaces().entrySet()){
            AgentUiPermission permission=ToolWindowHost.agentPermission(entry.getKey());
            AgentUiTargets.collect(entry.getValue(),"tool."+entry.getKey().name().toLowerCase(Locale.ROOT),permission,targets);
        }
        targets.removeIf(t->t.component() instanceof JPasswordField);
        actions(targets);return unique(targets);
    }
    private List<AgentUiTarget> unique(List<AgentUiTarget> targets){var map=new LinkedHashMap<String,AgentUiTarget>();for(var target:targets)map.putIfAbsent(target.id(),target);return map.values().stream().limit(4096).toList();}
    private boolean owned(Window window){for(Window owner=window.getOwner();owner!=null;owner=owner.getOwner())if(owner==editor)return true;return false;}
    private static boolean containsFileChooser(Component c){if(c instanceof JFileChooser)return true;if(c instanceof Container p)for(Component child:p.getComponents())if(containsFileChooser(child))return true;return false;}
    private void add(List<AgentUiTarget> targets,String id,String label,AgentUiPermission permission,AgentUiTarget.Action action){targets.add(new AgentUiTarget("action/"+id,label,editor.getRootPane(),permission,action,()->anchorFor(id)));}
    /**
     * Where the agent pointer goes for an action, in root-pane coordinates: the caret for source commands, the tab bar
     * for buffers, the header button, tool window or Explorer it changes, and the top of the window for commands that
     * open a palette there. Null falls back to the window centre.
     */
    Point anchorFor(String id){
        var pane=editor.getActivePane();var area=pane!=null&&!pane.isDisposed()&&pane.getTerminalPane()==null?pane.getTextArea():null;
        if(id.startsWith("find.")||id.equals("replace.open"))return editor.inlineFindBar.isShowing()?centre(editor.inlineFindBar):caret(area);
        if(id.startsWith("tabs.")||id.equals("buffers.open"))return editor.openEditorsBar!=null&&editor.openEditorsBar.isShowing()?centre(editor.openEditorsBar):caret(area);
        if(id.equals("explorer.toggle"))return centre(button("Toggle Explorer"));
        if(id.startsWith("pane.split."))return centre(button("Split and focus"));
        if(id.equals("preview.open")){Point p=centre(button("Markdown Preview"));return p!=null?p:caret(area);}
        if(id.equals("pane.close")||id.equals("terminal.close"))return pane==null?null:centre((JComponent)pane.getComponent());
        if(id.equals("search.text")){var surface=editor.toolWindowHost.agentSurfaces().get(ToolWindowHost.Tab.SEARCH);return surface!=null&&surface.isShowing()?centre(surface):null;}
        if(id.equals("tests.run")){var surface=editor.toolWindowHost.agentSurfaces().get(ToolWindowHost.Tab.TESTS);return surface!=null&&surface.isShowing()?centre(surface):null;}
        if(id.startsWith("git.")){var surface=editor.toolWindowHost.agentSurfaces().get(ToolWindowHost.Tab.GIT);return surface!=null&&surface.isShowing()?centre(surface):null;}
        if(id.startsWith("files."))return editor.fileExplorer!=null&&editor.fileExplorer.isShowing()?centre(editor.fileExplorer):null;
        if(id.startsWith("panel.")){
            for(var tab:ToolWindowHost.Tab.values())if(id.equals("panel."+tab.name().toLowerCase(Locale.ROOT))){var surface=editor.toolWindowHost.agentSurfaces().get(tab);if(surface!=null&&surface.isShowing())return centre(surface);}
            return null;
        }
        if(Set.of("line.open","symbols.open","navigation.back","navigation.forward","source.undo","source.redo","source.save","source.new","source.format","symbol.rename","code.actions","outline.toggle","symbol.definition","symbol.references").contains(id)||id.startsWith("completion."))return caret(area);
        // Palettes and pickers (files, buffers, commands, settings, themes) open near the top of the window.
        var root=editor.getRootPane();return root.isShowing()?new Point(root.getWidth()/2,Math.min(root.getHeight()/2,WorkbenchStyle.px(72))):null;
    }
    private Point caret(JTextArea area){
        if(area==null||!area.isShowing())return null;
        try{var view=area.modelToView2D(area.getCaretPosition());var visible=area.getVisibleRect();
            if(view!=null&&visible.contains(view.getCenterX(),view.getCenterY()))return SwingUtilities.convertPoint(area,new Point((int)view.getCenterX(),(int)view.getCenterY()),editor.getRootPane());
            return SwingUtilities.convertPoint(area,new Point((int)visible.getCenterX(),(int)visible.getCenterY()),editor.getRootPane());
        }catch(BadLocationException unavailable){return null;}
    }
    private Point centre(Component component){
        if(component==null||!component.isShowing())return null;
        return SwingUtilities.convertPoint(component,new Point(component.getWidth()/2,component.getHeight()/2),editor.getRootPane());
    }
    private AbstractButton button(String name){return findButton(editor.getRootPane().getContentPane(),name,0);}
    private static AbstractButton findButton(Component component,String name,int depth){
        if(depth>16)return null;
        if(component instanceof AbstractButton button&&component.isShowing()&&(name.equals(button.getToolTipText())||button.getAccessibleContext()!=null&&name.equals(button.getAccessibleContext().getAccessibleName())))return button;
        if(component instanceof Container parent)for(Component child:parent.getComponents()){var found=findButton(child,name,depth+1);if(found!=null)return found;}
        return null;
    }
    private void menu(List<AgentUiTarget> targets,String id,String label,AgentUiPermission permission,PlainKeymap.Action action){add(targets,id,label,permission,v->editor.inputController.performAgentMenuAction(action));}
    private void actions(List<AgentUiTarget> targets){
        menu(targets,"find.open","Find",AgentUiPermission.NAVIGATE,PlainKeymap.Action.FIND);
        menu(targets,"find.next","Find next",AgentUiPermission.NAVIGATE,PlainKeymap.Action.FIND_NEXT);
        menu(targets,"find.previous","Find previous",AgentUiPermission.NAVIGATE,PlainKeymap.Action.FIND_PREVIOUS);
        menu(targets,"replace.open","Replace in file",AgentUiPermission.EDIT,PlainKeymap.Action.REPLACE);
        menu(targets,"line.open","Go to Line",AgentUiPermission.NAVIGATE,PlainKeymap.Action.GO_TO_LINE);
        menu(targets,"navigation.back","Go back",AgentUiPermission.NAVIGATE,PlainKeymap.Action.NAVIGATE_BACK);
        menu(targets,"navigation.forward","Go forward",AgentUiPermission.NAVIGATE,PlainKeymap.Action.NAVIGATE_FORWARD);
        menu(targets,"tabs.next","Next buffer",AgentUiPermission.NAVIGATE,PlainKeymap.Action.NEXT_BUFFER);
        menu(targets,"tabs.previous","Previous buffer",AgentUiPermission.NAVIGATE,PlainKeymap.Action.PREVIOUS_BUFFER);
        menu(targets,"tabs.close","Close buffer",AgentUiPermission.EDIT,PlainKeymap.Action.CLOSE);
        menu(targets,"source.undo","Undo",AgentUiPermission.EDIT,PlainKeymap.Action.UNDO);
        menu(targets,"source.redo","Redo",AgentUiPermission.EDIT,PlainKeymap.Action.REDO);
        add(targets,"source.new","New file",AgentUiPermission.EDIT,v->{editor.inputController.performAgentMenuAction(PlainKeymap.Action.NEW);created.add(editor.getCurrentBuffer());});
        add(targets,"source.save","Save",AgentUiPermission.EDIT,v->save("",false));
        add(targets,"files.open","Find project file",AgentUiPermission.NAVIGATE,v->editor.showMessage(editor.treeGitController.showAgentFileFinder(root,this::current)));
        add(targets,"buffers.open","Switch buffer",AgentUiPermission.NAVIGATE,v->{if(!editor.buffers.stream().allMatch(this::allowed))throw fail(WorkspaceApiException.Code.PROJECT_UNAUTHORIZED);editor.showMessage(editor.showBufferFinder());});
        add(targets,"commands.open","Command palette",AgentUiPermission.TOOLS,v->{for(var cap:List.of(AgentUiPermission.EDIT,AgentUiPermission.FILES,AgentUiPermission.VCS,AgentUiPermission.APPEARANCE))if(!permitted(cap))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);editor.showMessage(editor.showCommandPalette());});
        menu(targets,"symbols.open","Document symbols",AgentUiPermission.NAVIGATE,PlainKeymap.Action.SYMBOLS);
        add(targets,"explorer.toggle","Toggle Explorer",AgentUiPermission.NAVIGATE,v->editor.showMessage(editor.treeGitController.handleTreeCommand("toggle")));
        add(targets,"outline.toggle","Toggle Outline",AgentUiPermission.NAVIGATE,v->editor.toggleOutline());
        add(targets,"pane.split.vertical","Split editor vertically",AgentUiPermission.NAVIGATE,v->editor.showMessage(editor.splitWindow(true)));
        add(targets,"pane.split.horizontal","Split editor horizontally",AgentUiPermission.NAVIGATE,v->editor.showMessage(editor.splitWindow(false)));
        add(targets,"pane.close","Close pane",AgentUiPermission.NAVIGATE,v->editor.showMessage(editor.closeActiveWindow()));
        add(targets,"right.hide","Hide right sidebar",AgentUiPermission.NAVIGATE,v->editor.workbenchDocks.showRight(false));
        add(targets,"bottom.hide","Hide bottom tools",AgentUiPermission.NAVIGATE,v->editor.workbenchDocks.showBottom(false));
        for(var tab:ToolWindowHost.Tab.values())add(targets,"panel."+tab.name().toLowerCase(Locale.ROOT),"Open "+tab,ToolWindowHost.agentPermission(tab),v->editor.showToolWindow(tab));
        add(targets,"completion.show","Show completion suggestions",AgentUiPermission.NAVIGATE,v->editor.inputController.showInlineCompletion());
        add(targets,"completion.accept","Accept current completion",AgentUiPermission.EDIT,v->acceptCompletion());
        add(targets,"completion.next","Next completion",AgentUiPermission.NAVIGATE,v->editor.completionPopupNavigate(1));
        add(targets,"completion.previous","Previous completion",AgentUiPermission.NAVIGATE,v->editor.completionPopupNavigate(-1));
        add(targets,"completion.dismiss","Dismiss completions",AgentUiPermission.NAVIGATE,v->editor.dismissCompletionPopup());
        add(targets,"preview.open","Open Markdown preview",AgentUiPermission.NAVIGATE,v->{checkActiveSource(false);editor.showMessage(editor.markdownController.openPreviewForAgent());});
        add(targets,"terminal.new","New project terminal",AgentUiPermission.TOOLS,v->editor.showMessage(editor.terminalController.openProjectTerminal(root)));
        add(targets,"terminal.close","Close terminal",AgentUiPermission.TOOLS,v->{if(editor.getActivePane().getTerminalPane()==null)throw fail(WorkspaceApiException.Code.UNSUPPORTED);if(!checkedPaths.containsKey(editor.getActivePane().getTerminalPane().getWorkingDirectory().toPath().toAbsolutePath().normalize()))throw fail(WorkspaceApiException.Code.PROJECT_UNAUTHORIZED);editor.closeTerminalSession(editor.getCurrentBuffer());});
        add(targets,"symbol.rename","Rename symbol at the caret",AgentUiPermission.EDIT,v->{checkActiveSource(true);editor.showMessage(editor.lspRename(v));});
        add(targets,"source.format","Format document",AgentUiPermission.EDIT,v->{checkActiveSource(true);formatVisibly();});
        add(targets,"code.actions","Code actions at the caret",AgentUiPermission.EDIT,v->{checkActiveSource(true);editor.showMessage(editor.lspCodeActions(v));});
        targets.add(new AgentUiTarget("action/search.text",searchSequence==0?"Find in files":"Find in files #"+searchSequence+" "+searchSummary,editor.getRootPane(),AgentUiPermission.NAVIGATE,this::searchText,()->anchorFor("search.text"),()->searchResults));
        targets.add(new AgentUiTarget("action/files.find",filesSequence==0?"Find files":"Find files #"+filesSequence+" "+filesSummary,editor.getRootPane(),AgentUiPermission.NAVIGATE,this::findFiles,()->anchorFor("files.find"),()->filesResults));
        targets.add(new AgentUiTarget("action/symbol.definition",definitionSequence==0?"Go to definition":"Go to definition #"+definitionSequence+" "+definitionSummary,editor.getRootPane(),AgentUiPermission.NAVIGATE,v->symbol(false,v),()->anchorFor("symbol.definition"),()->definitionResults));
        targets.add(new AgentUiTarget("action/symbol.references",referencesSequence==0?"Find references":"Find references #"+referencesSequence+" "+referencesSummary,editor.getRootPane(),AgentUiPermission.NAVIGATE,v->symbol(true,v),()->anchorFor("symbol.references"),()->referencesResults));
        for(var admin:List.of(List.of("commands","Allowed agent commands",AgentUiPermission.TOOLS),List.of("workspace","Workspace folders",AgentUiPermission.NAVIGATE),
                List.of("quit","Quit Shed",AgentUiPermission.NAVIGATE),List.of("language","Language services",AgentUiPermission.TOOLS))){
            String name=(String)admin.get(0),label=(String)admin.get(1);
            targets.add(new AgentUiTarget("action/admin."+name,label+(adminSequence.getOrDefault(name,0)==0?"":" #"+adminSequence.get(name)+" "+adminSummary.getOrDefault(name,"")),editor.getRootPane(),(AgentUiPermission)admin.get(2),v->runAdmin(name,v),()->anchorFor("admin."+name),()->adminResults.getOrDefault(name,List.of())));
        }
        targets.add(new AgentUiTarget("action/tests.run",testsSequence==0?"Run tests":"Run tests #"+testsSequence+" "+testsSummary,editor.getRootPane(),AgentUiPermission.TOOLS,this::runTests,()->anchorFor("tests.run"),()->testsResults));
        for(String operation:List.of("stage","unstage","commit","branch","switch","fetch","pull","push","conflicts","resolve","continue","log","diff","show"))
            targets.add(new AgentUiTarget("action/git."+operation,"Git "+operation+(gitSequence==0?"":" #"+gitSequence+" "+gitResult),editor.getRootPane(),AgentUiPermission.VCS,v->changeGit(operation,v),()->anchorFor("git."+operation),()->gitResults));
        add(targets,"settings.set",settingSequence==0?"Change a setting":"Change a setting #"+settingSequence+" "+settingResult,AgentUiPermission.APPEARANCE,this::changeSetting);
        add(targets,"settings.open","Settings",AgentUiPermission.APPEARANCE,v->editor.showMessage(editor.showSettingsInspector()));
        add(targets,"themes.open","Theme gallery",AgentUiPermission.APPEARANCE,v->editor.showMessage(editor.showThemes()));
        add(targets,"focus.toggle","Focus mode",AgentUiPermission.NAVIGATE,v->editor.showMessage(editor.focusModeController.handleFocusCommand("toggle")));
        for(String density:List.of("compact","default","comfortable"))add(targets,"density."+density,"Set "+density+" density",AgentUiPermission.APPEARANCE,v->editor.showMessage(editor.commandHandler.execute("density "+density)));
        add(targets,"files.save-as","Save to a project path",AgentUiPermission.FILES,v->save(v,true));
        add(targets,"files.folder","Checked empty-folder operation",AgentUiPermission.FILES,this::folderChange);
        add(targets,"files.change","Checked project file changes",AgentUiPermission.FILES,this::fileChanges);
    }
    public boolean deferKey(AgentUiTarget target,String key){if(AgentTerminalInput.of(target.component())!=null)return false;return (target.component() instanceof JMenuItem||target.component() instanceof JTextField)&&key.equals("ENTER")||target.id().startsWith("tabs/")&&key.equals("DELETE")||deferKey(key);}
    public boolean deferKey(String key){
        var action=keyAction(editor.getRootPane(),key.replace("mod ",System.getProperty("os.name","").startsWith("Mac")?"meta ":"control "));
        return Set.of(PlainKeymap.Action.OPEN,PlainKeymap.Action.FIND_FILE,PlainKeymap.Action.SAVE_AS,PlainKeymap.Action.COMMANDS,PlainKeymap.Action.GO_TO_LINE,PlainKeymap.Action.SYMBOLS,PlainKeymap.Action.CLOSE).contains(action)||action==PlainKeymap.Action.SAVE&&editor.getCurrentBuffer().getFile()==null;
    }
    private PlainKeymap.Action keyAction(JComponent component,String key){
        var stroke=KeyStroke.getKeyStroke(key);if(stroke==null)return PlainKeymap.Action.NONE;
        var event=new KeyEvent(component,KeyEvent.KEY_PRESSED,System.currentTimeMillis(),stroke.getModifiers(),stroke.getKeyCode(),KeyEvent.CHAR_UNDEFINED);
        String custom=editor.configManager.actionKeybinding(editor.modeKey(editor.editorState.mode),event);
        PlainKeymap.Action action=PlainKeymap.Action.NONE;
        if(custom!=null){
            for(var candidate:PlainKeymap.Action.values())if(custom.equals(candidate.exCommand())){action=candidate;break;}
            if(custom.equals("find"))action=PlainKeymap.Action.FIND;
            if(action==PlainKeymap.Action.NONE)throw fail(WorkspaceApiException.Code.UNSUPPORTED);
        }else action=PlainKeymap.actionFor(event);
        return action;
    }
    public boolean shortcut(AgentUiTarget target,String key){
        if(target.id().startsWith("tabs/")&&key.equals("DELETE")&&!permitted(AgentUiPermission.EDIT))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);
        if(key.equals("ESCAPE")&&MenuSelectionManager.defaultManager().getSelectedPath().length>0){MenuSelectionManager.defaultManager().clearSelectedPath();return true;}
        if(key.equals("ENTER")&&target.component() instanceof JMenuItem){invoke(target,"");return true;}
        if(target.component()==editor.completionList&&key.equals("ENTER")){acceptCompletion();return true;}
        if(pane(target.component())!=null&&editor.isCompletionPopupVisible()&&Set.of("DOWN","UP","ENTER","TAB","ESCAPE").contains(key)){
            checkActiveSource(false);if(key.equals("DOWN")||key.equals("UP"))editor.completionPopupNavigate(key.equals("DOWN")?1:-1);
            else if(key.equals("ESCAPE"))editor.dismissCompletionPopup();else{if(!permitted(AgentUiPermission.EDIT))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);checkActiveSource(true);acceptCompletion();}return true;
        }
        var action=keyAction(target.component(),key);if(action==PlainKeymap.Action.NONE)return false;
        switch(action){
            case OPEN,FIND_FILE->{editor.showMessage(editor.treeGitController.showAgentFileFinder(root,this::current));return true;}
            case SAVE->{save("",false);return true;}
            case SAVE_AS->{save("",true);return true;}
            case QUIT,OPEN_FOLDER->throw fail(WorkspaceApiException.Code.UNSUPPORTED);
            case COMMANDS->{for(var cap:List.of(AgentUiPermission.TOOLS,AgentUiPermission.EDIT,AgentUiPermission.FILES,AgentUiPermission.VCS,AgentUiPermission.APPEARANCE))if(!permitted(cap))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);}
            case NEXT_BUFFER,PREVIOUS_BUFFER,NAVIGATE_BACK,NAVIGATE_FORWARD->{if(!editor.buffers.stream().allMatch(this::allowed))throw fail(WorkspaceApiException.Code.PROJECT_UNAUTHORIZED);}
            case UNDO,REDO,NEW,CLOSE,REPLACE->{if(!permitted(AgentUiPermission.EDIT))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);}
            default->{}
        }
        if(Set.of(PlainKeymap.Action.UNDO,PlainKeymap.Action.REDO).contains(action))checkActiveSource(true);
        if(Set.of(PlainKeymap.Action.FIND,PlainKeymap.Action.REPLACE,PlainKeymap.Action.GO_TO_LINE,PlainKeymap.Action.SYMBOLS,PlainKeymap.Action.CLOSE).contains(action))checkActiveSource(false);
        editor.inputController.performAgentMenuAction(action);if(action==PlainKeymap.Action.NEW)created.add(editor.getCurrentBuffer());return true;
    }
    private void acceptCompletion(){
        checkActiveSource(true);if(!permitted(AgentUiPermission.EDIT))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);
        if(!editor.isCompletionPopupVisible())throw fail(WorkspaceApiException.Code.BOUNDARY_UNAVAILABLE);
        var pane=editor.getActivePane();var area=pane.getTextArea();
        editor.inputController.completionPopupAccept(result->{desiredCaret=result.caret();try{edit(new AgentUiTarget("editor.active","Active editor",area,AgentUiPermission.EDIT,null),0,area.getDocument().getLength(),result.text());}catch(BadLocationException invalid){throw fail(WorkspaceApiException.Code.INVALID_OFFSET);}finally{desiredCaret=null;}});
    }
    private void save(String value,boolean saveAs){
        checkActiveSource(true);if(!permitted(AgentUiPermission.EDIT))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);
        var buffer=editor.getCurrentBuffer();if(!saveAs&&buffer.getFile()!=null){editor.showMessage(editor.documents.save("",false,false));return;}
        if(!permitted(AgentUiPermission.FILES))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);
        String path=value;if(path.isBlank()){dialogPermission=AgentUiPermission.FILES;path=askSavePath(buffer.getFile()==null?"Untitled.txt":root.relativize(buffer.getFile().toPath()).toString());}
        if(path==null)return;String chosen=path;long revision=buffer.documentRevision();
        editor.asyncJobService.submit("agent project save path",token->{if(token.isCancelled()||!currentPermission(AgentUiPermission.FILES))throw fail(WorkspaceApiException.Code.AUTHORIZATION_REVOKED);Path destination=WorkspacePaths.resolve(root,chosen);sourcePolicy.checkPath(root.relativize(destination),AgentPolicy.Capability.APPLY);return destination;},(job,destination,error)->{
            if(!current())return;if(error!=null){editor.showMessage("Project Save As path is unavailable");return;}
            if(editor.getCurrentBuffer()!=buffer||buffer.documentRevision()!=revision||!permitted(AgentUiPermission.FILES)||!permitted(AgentUiPermission.EDIT)){editor.showMessage("Save As context changed; no save requested");return;}
            editor.showMessage(editor.documents.save(destination.toString(),false,false));
        });
    }
    /** Modal workbench prompt for the agent's Save As; null when cancelled. */
    private String askSavePath(String initial){
        var field=FlatWorkbenchControls.textField("folder/File.java");field.setName("agent.saveAs.path");field.setText(initial);field.selectAll();
        String[] chosen={null};
        var prompt=new AgentPrompt(editor,"agent.saveAs","Save As","Save as a project file","Save",true)
            .detail("Path relative to "+(root.getFileName()==null?root.toString():root.getFileName().toString()))
            .body(field).focus(field);
        prompt.getRootPane().setDefaultButton(null);
        field.addActionListener(e->{if(!field.getText().isBlank()){chosen[0]=field.getText().trim();prompt.dispose();}});
        prompt.onPrimary(()->{if(field.getText().isBlank())return "Enter a project-relative path.";chosen[0]=field.getText().trim();return null;});
        prompt.open(editor,460,170);
        return chosen[0];
    }
    /** Formats the active file and shows the changed lines as the agent's edit, as it would show a typed edit. */
    private void formatVisibly(){
        var pane=editor.getActivePane();var buffer=pane.getBuffer();String before=buffer.getContent();long revision=buffer.documentRevision();
        editor.showMessage(editor.formatCurrentBuffer());
        // Language-server and external formatters finish asynchronously; mark the change once it lands.
        var watch=new javax.swing.Timer(120,null);long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10);
        watch.addActionListener(e->{
            if(!current()||pane.isDisposed()||pane.getBuffer()!=buffer||System.nanoTime()>until){watch.stop();return;}
            if(buffer.documentRevision()==revision)return;
            watch.stop();String after=buffer.getContent();int start=0;while(start<Math.min(before.length(),after.length())&&before.charAt(start)==after.charAt(start))start++;
            int endBefore=before.length(),endAfter=after.length();while(endBefore>start&&endAfter>start&&before.charAt(endBefore-1)==after.charAt(endAfter-1)){endBefore--;endAfter--;}
            if(endAfter>start){pane.agentPresentation().showApplied(start,endAfter);pane.agentPresentation().setAgentName(activeAgent);}
        });
        watch.start();
    }
    private void checkActiveSource(boolean write){var buffer=editor.getCurrentBuffer();if(!allowed(buffer))throw fail(WorkspaceApiException.Code.PROJECT_UNAUTHORIZED);if(write&&buffer.getFile()!=null)sourcePolicy.checkPath(root.relativize(checkedPaths.get(buffer.getFile().toPath().toAbsolutePath().normalize())),AgentPolicy.Capability.APPLY);}
    private void folderChange(String value){
        var request=AgentProjectFolders.parse(value);editor.asyncJobService.submit("agent project folder",token->AgentProjectFolders.apply(root,request,sourcePolicy,()->!token.isCancelled()&&currentPermission(AgentUiPermission.FILES)),(job,result,error)->{if(!current())return;editor.showMessage(error==null?result:"Project folder operation failed: "+error.getMessage());if(error==null)revealChange(request.kind().equals("delete")?parentOf(request.path()):request.kind().equals("rename")?request.destination():request.path());else if(editor.fileExplorer!=null)editor.fileExplorer.refreshExternalChanges();});
    }
    private void fileChanges(String value){
        var inputs=EditorProjectChanges.parse(MiniJson.parseStrict(value));
        for(var input:inputs){if(input.kind()==WorkspaceProposalService.Kind.TEXT&&!permitted(AgentUiPermission.EDIT))throw fail(WorkspaceApiException.Code.PERMISSION_DENIED);sourcePolicy.checkPath(Path.of(input.document()),AgentPolicy.Capability.APPLY);if(input.destination()!=null)sourcePolicy.checkPath(Path.of(input.destination()),AgentPolicy.Capability.APPLY);}
        var documents=editor.workspaceDocuments();var config=editor.configManager;
        editor.asyncJobService.submit("agent project files",token->{
            if(!currentPermission(AgentUiPermission.FILES))throw fail(WorkspaceApiException.Code.AUTHORIZATION_REVOKED);
            var workspace=new WorkspaceQueryService(root,sourcePolicy,documents);
            var proposals=new WorkspaceProposalService(workspace,documents,Path.of(config.getSessionDirectory(),"agent-workspace",workspace.workspaceId()),"agent-ui");
            var proposed=proposals.propose(UUID.randomUUID().toString(),"approved project UI","file changes",inputs);
            if(token.isCancelled()||!currentPermission(AgentUiPermission.FILES))throw fail(WorkspaceApiException.Code.AUTHORIZATION_REVOKED);
            return proposals.apply((String)proposed.get("id"),((Number)proposed.get("revision")).intValue());
        },(job,result,error)->{if(!current())return;editor.showMessage(error==null?"Project files updated":"Project files could not be updated");
            if(error!=null){if(editor.fileExplorer!=null)editor.fileExplorer.refreshExternalChanges();return;}
            var first=inputs.getFirst();revealChange(first.kind()==WorkspaceProposalService.Kind.DELETE?parentOf(first.document()):first.destination()!=null?first.destination():first.document());});
    }
    private int settingSequence;private String settingResult="";
    private int searchSequence,filesSequence;private String searchSummary="",filesSummary="";private boolean finding;
    private List<String> searchResults=List.of(),filesResults=List.of();
    /** Value {"query":..., "mode":"literal|regex|word", "matchCase":bool, "include":glob, "exclude":glob}; typed into the Search panel. */
    private void searchText(String value){
        var request=MiniJson.asObject(MiniJson.parseStrict(value));
        if(AgentFindActions.searchProblem(request)!=null)throw fail(WorkspaceApiException.Code.INVALID_REQUEST);
        if(finding)throw fail(WorkspaceApiException.Code.BUSY);
        finding=true;var found=new ArrayList<String>();
        AgentFindActions.search(editor,request,activeAgent,motion(),found,result->{finding=false;if(closed)return;searchResults=List.copyOf(found);searchSequence++;searchSummary=result;});
    }
    /** Value {"pattern":...}: a glob such as src/**&#47;*.java, or a file name typed into the file finder. */
    private void findFiles(String value){
        var request=MiniJson.asObject(MiniJson.parseStrict(value));
        if(AgentFindActions.filesProblem(request)!=null)throw fail(WorkspaceApiException.Code.INVALID_REQUEST);
        if(finding)throw fail(WorkspaceApiException.Code.BUSY);
        finding=true;var found=new ArrayList<String>();
        AgentFindActions.files(editor,request,activeAgent,motion(),found,result->{finding=false;if(closed)return;filesResults=List.copyOf(found);filesSequence++;filesSummary=result;});
    }
    private int definitionSequence,referencesSequence;private String definitionSummary="",referencesSummary="";private boolean lookingUp;
    private List<String> definitionResults=List.of(),referencesResults=List.of();
    /** Value {} for the symbol at the caret, or {"line":n,"column":n} (1-based) in the active file. */
    private void symbol(boolean references,String value){
        var request=MiniJson.asObject(MiniJson.parseStrict(value.isBlank()?"{}":value));
        if(AgentSymbolActions.problem(request)!=null)throw fail(WorkspaceApiException.Code.INVALID_REQUEST);
        checkActiveSource(false);
        if(lookingUp)throw fail(WorkspaceApiException.Code.BUSY);
        lookingUp=true;var found=new ArrayList<String>();
        AgentSymbolActions.run(editor,references,request,activeAgent,motion(),found,result->{lookingUp=false;if(closed)return;
            if(references){referencesResults=List.copyOf(found);referencesSequence++;referencesSummary=result;}else{definitionResults=List.copyOf(found);definitionSequence++;definitionSummary=result;}});
    }
    private final Map<String,Integer> adminSequence=new HashMap<>();private final Map<String,String> adminSummary=new HashMap<>();private final Map<String,List<String>> adminResults=new HashMap<>();private boolean adminRunning;
    /** Value per AgentAdminActions.problem; steps that widen what agents may do are confirmed by the person. */
    private void runAdmin(String name,String value){
        var request=MiniJson.asObject(MiniJson.parseStrict(value.isBlank()?"{}":value));
        if(request==null||AgentAdminActions.problem(name,request)!=null)throw fail(WorkspaceApiException.Code.INVALID_REQUEST);
        if(adminRunning)throw fail(WorkspaceApiException.Code.BUSY);
        adminRunning=true;var found=new ArrayList<String>();
        AgentAdminActions.run(editor,name,request,activeAgent,motion(),found,result->{adminRunning=false;if(closed)return;adminResults.put(name,List.copyOf(found));adminSequence.merge(name,1,Integer::sum);adminSummary.put(name,result);editor.showMessage(result);});
    }
    private int testsSequence;private String testsSummary="";private boolean testing;private List<String> testsResults=List.of();
    /** Value per AgentTestActions.problem, e.g. {"mode":"run","ids":["shed.FooTest"]}; done in the Tests panel. */
    private void runTests(String value){
        var request=MiniJson.asObject(MiniJson.parseStrict(value.isBlank()?"{}":value));
        if(request==null||AgentTestActions.problem(request)!=null)throw fail(WorkspaceApiException.Code.INVALID_REQUEST);
        if(testing)throw fail(WorkspaceApiException.Code.BUSY);
        testing=true;var found=new ArrayList<String>();
        AgentTestActions.run(editor,request,activeAgent,motion(),found,result->{testing=false;if(closed)return;testsResults=List.copyOf(found);testsSequence++;testsSummary=result;editor.showMessage(result);});
    }
    private int gitSequence;private String gitResult="";private boolean gitRunning;private List<String> gitResults=List.of();
    /** Value per AgentGitActions.problem, e.g. {"message":"Fix typo","paths":["README.md"]}; done visibly in Source Control. */
    private void changeGit(String operation,String value){
        var request=MiniJson.asObject(MiniJson.parseStrict(value.isBlank()?"{}":value));
        if(request==null||AgentGitActions.problem(operation,request)!=null)throw fail(WorkspaceApiException.Code.INVALID_REQUEST);
        if(gitRunning)throw fail(WorkspaceApiException.Code.BUSY);
        gitRunning=true;
        var found=new ArrayList<String>();
        AgentGitActions.run(editor,operation,request,activeAgent,motion(),found,result->{gitRunning=false;if(closed)return;gitResults=List.copyOf(found);gitSequence++;gitResult=result;editor.showMessage(result);});
    }
    /** Value {"key":..., "value":...}: changes one setting visibly through the Settings window (see SettingsEditorDialog.agentSet). */
    private void changeSetting(String value){
        var request=MiniJson.asObject(MiniJson.parseStrict(value));
        if(request==null||!request.keySet().equals(Set.of("key","value"))||!(request.get("key") instanceof String key)||!(request.get("value") instanceof String setting)||key.length()>128||setting.length()>4096)throw fail(WorkspaceApiException.Code.INVALID_REQUEST);
        var tidy=new AgentWindowTidy(editor);
        SettingsEditorDialog.agentSet(editor,key,setting,activeAgent,motion(),result->{tidy.tidy();if(closed)return;settingSequence++;settingResult=result;editor.showMessage(result);});
    }
    private static String parentOf(String relative){Path parent=Path.of(relative).getParent();return parent==null?"":parent.toString();}
    /** Shows a file change the agent made: the Explorer reveals the path and the agent pointer rests on it. */
    private void revealChange(String relative){
        var explorer=editor.fileExplorer;if(explorer==null||!explorer.isShowing())return;
        explorer.refreshExternalChanges();
        Path path=relative.isEmpty()?root:WorkspacePaths.resolve(root,relative);
        explorer.reveal(path.toFile(),row->{if(row!=null&&current())presence.glideTo(explorer.tree(),new Point((int)row.getCenterX(),(int)row.getCenterY()),activeAgent,motion(),"writing");});
    }
    private boolean currentPermission(AgentUiPermission permission){try{var task=new java.util.concurrent.FutureTask<Boolean>(() -> current()&&permitted(permission));SwingUtilities.invokeLater(task);return task.get(1,java.util.concurrent.TimeUnit.SECONDS);}catch(Exception unavailable){return false;}}
    @Override public void close(){if(closed)return;closed=true;for(Window window:Window.getWindows())if(window instanceof JDialog dialog&&dialog.isShowing()&&owned(dialog)&&!previousWindows.contains(dialog)&&!Objects.toString(dialog.getName(),"").startsWith("agent.approval"))dialog.dispose();previousWindows.clear();if(editor.getRootPane().getClientProperty(OWNER)==this)editor.getRootPane().putClientProperty(OWNER,null);if(tour!=null){tour.close();tour=null;}session.close();created.clear();dialogPermissions.clear();}
    private static WorkspaceApiException fail(WorkspaceApiException.Code code){return new WorkspaceApiException(code,"Project UI interaction unavailable: "+code);}
}
