package shed;

import java.awt.*;
import java.awt.event.*;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;
import javax.swing.*;

/** Temporary human-input shield. It never becomes a document or caret owner. */
final class AgentEditorOwnership implements AutoCloseable {
    private final JRootPane root;
    private final Component previous;
    private final boolean visible;
    private final Supplier<List<EditorPane>> panes;
    private record Target(java.lang.ref.WeakReference<EditorPane> pane,boolean editable) {
        void restore(javax.swing.text.JTextComponent area){var owner=pane.get();if(owner!=null&&!owner.isDisposed())area.setEditable(editable);}
    }
    private final Map<javax.swing.text.JTextComponent,Target> editable=new IdentityHashMap<>();
    private final Map<JMenu,Boolean> menus=new IdentityHashMap<>();
    private final KeyEventDispatcher keys;
    private final JPanel shield=new JPanel(new BorderLayout());
    private boolean closed;
    /** Where the person dragged the control strip, as an offset from its top-right home; kept for this run. */
    private static Point moved;
    private final java.beans.PropertyChangeListener guardEditable=event->{
        if(!closed&&Boolean.TRUE.equals(event.getNewValue())&&event.getSource() instanceof javax.swing.text.JTextComponent area)area.setEditable(false);
    };
    AgentEditorOwnership(JRootPane root,Supplier<List<EditorPane>> panes,String agent,Runnable takeBack) {
        if(!SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Editor ownership belongs to the EDT");
        this.root=root;this.panes=panes;previous=root.getGlassPane();visible=previous.isVisible();
        shield.setOpaque(false);shield.setName("agent.controlShield");
        // A raised pill under the menu bar: who has control, and the one way back.
        int gap=WorkbenchStyle.px(8);
        var strip=new JPanel(new FlowLayout(FlowLayout.TRAILING,gap,0)){
            @Override protected void paintComponent(Graphics graphics){var g=(Graphics2D)graphics.create();try{g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);int arc=WorkbenchStyle.px(10);
                var fill=UIManager.getColor("shed.raised");g.setColor(fill==null?getBackground():fill);g.fillRoundRect(0,0,getWidth()-1,getHeight()-1,arc,arc);
                var line=UIManager.getColor("shed.border");if(line!=null){g.setColor(line);g.drawRoundRect(0,0,getWidth()-1,getHeight()-1,arc,arc);}}finally{g.dispose();}}
        };
        strip.setOpaque(false);strip.setName("agent.controlStrip");strip.setBorder(BorderFactory.createEmptyBorder(gap/2,gap/2,gap/2,gap/2));
        // Six dots at the leading edge: the strip can be dragged out of the way.
        var grip=new JComponent(){
            @Override protected void paintComponent(Graphics graphics){var g=(Graphics2D)graphics.create();try{
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                var muted=UIManager.getColor("shed.muted");g.setColor(muted==null?Color.GRAY:muted);
                int dot=WorkbenchStyle.px(3),step=WorkbenchStyle.px(5),x=(getWidth()-step-dot)/2,y=(getHeight()-2*step-dot)/2;
                for(int column=0;column<2;column++)for(int row=0;row<3;row++)g.fillOval(x+column*step,y+row*step,dot,dot);
            }finally{g.dispose();}}
        };
        grip.setName("agent.controlGrip");grip.setPreferredSize(new Dimension(WorkbenchStyle.px(12),WorkbenchStyle.px(20)));
        grip.setCursor(Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR));grip.setToolTipText("Drag to move");strip.add(grip);
        var label=new JLabel(agent+" has control",ProviderIcons.forValue(agent,UIManager.getColor("shed.raised")),SwingConstants.LEADING);label.putClientProperty("html.disable",true);strip.add(label);
        var hint=new JLabel("Ctrl+Shift+Esc");hint.setForeground(UIManager.getColor("shed.muted"));strip.add(hint);
        var stop=FlatWorkbenchControls.button("Take Back Control");stop.setName("agent.takeBack");stop.setToolTipText("Return control to you (Ctrl+Shift+Escape)");stop.addActionListener(e->takeBack.run());strip.add(stop);
        // The strip starts at the top right and the person can drag it anywhere in the window by its grip; the place is kept for this run.
        int topInset=(root.getJMenuBar()==null?0:root.getJMenuBar().getHeight())+gap,rightInset=gap+WorkbenchStyle.px(4);
        shield.setLayout(new LayoutManager(){
            public void addLayoutComponent(String name,Component c){}
            public void removeLayoutComponent(Component c){}
            public Dimension preferredLayoutSize(Container parent){return parent.getSize();}
            public Dimension minimumLayoutSize(Container parent){return new Dimension();}
            public void layoutContainer(Container parent){
                var size=strip.getPreferredSize();int x=parent.getWidth()-size.width-rightInset,y=topInset;
                if(moved!=null){x+=moved.x;y+=moved.y;}
                x=Math.clamp(x,0,Math.max(0,parent.getWidth()-size.width));y=Math.clamp(y,0,Math.max(0,parent.getHeight()-size.height));
                strip.setBounds(x,y,size.width,size.height);
            }
        });
        shield.add(strip);
        var drag=new MouseAdapter(){
            Point pressed,start;
            @Override public void mousePressed(MouseEvent e){if(!SwingUtilities.isLeftMouseButton(e))return;pressed=e.getLocationOnScreen();start=moved==null?new Point():new Point(moved);}
            @Override public void mouseDragged(MouseEvent e){
                if(pressed==null)return;var at=e.getLocationOnScreen();
                // Keep the stored offset within the window so the strip can't be lost off an edge.
                var size=strip.getPreferredSize();int baseX=shield.getWidth()-size.width-rightInset;
                int x=Math.clamp(baseX+start.x+at.x-pressed.x,0,Math.max(0,shield.getWidth()-size.width))-baseX;
                int y=Math.clamp(topInset+start.y+at.y-pressed.y,0,Math.max(0,shield.getHeight()-size.height))-topInset;
                moved=new Point(x,y);shield.revalidate();shield.repaint();
            }
            @Override public void mouseReleased(MouseEvent e){pressed=null;}
        };
        for(Component handle:List.of(strip,grip,label,hint)){handle.addMouseListener(drag);handle.addMouseMotionListener(drag);}
        shield.addMouseListener(new MouseAdapter(){});shield.addMouseMotionListener(new MouseMotionAdapter(){});shield.addMouseWheelListener(e->e.consume());
        keys=e->{
            if(closed||!(e.getSource() instanceof Component c)||!SwingUtilities.isDescendingFrom(c,root))return false;
            if(e.getID()==KeyEvent.KEY_PRESSED&&e.getKeyCode()==KeyEvent.VK_ESCAPE&&e.isControlDown()&&e.isShiftDown()){takeBack.run();return true;}
            return !SwingUtilities.isDescendingFrom(c,strip);
        };
        KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keys);
        if(root.getJMenuBar()!=null)for(int i=0;i<root.getJMenuBar().getMenuCount();i++){var menu=root.getJMenuBar().getMenu(i);if(menu!=null){menus.put(menu,menu.isEnabled());menu.setEnabled(false);}}
        refresh();root.setGlassPane(shield);shield.setVisible(true);stop.requestFocusInWindow();
    }
    void refresh() {
        if(closed)return;
        var live=Collections.newSetFromMap(new IdentityHashMap<javax.swing.text.JTextComponent,Boolean>());
        for(var pane:panes.get())if(!pane.isDisposed()) {var area=pane.getTextArea();live.add(area);if(!editable.containsKey(area)){editable.put(area,new Target(new java.lang.ref.WeakReference<>(pane),area.isEditable()));area.addPropertyChangeListener("editable",guardEditable);}area.setEditable(false);}
        editable.keySet().removeIf(area->{if(live.contains(area))return false;area.removePropertyChangeListener("editable",guardEditable);editable.get(area).restore(area);return true;});
    }
    void enableAgentMenus() { if(!closed)menus.forEach(JMenu::setEnabled); }
    @Override public void close() {
        if(!SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Editor ownership belongs to the EDT");
        if(closed)return;closed=true;
        KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keys);
        editable.forEach((area,value)->{area.removePropertyChangeListener("editable",guardEditable);value.restore(area);});editable.clear();menus.forEach(JMenu::setEnabled);menus.clear();
        shield.setVisible(false);if(root.getGlassPane()==shield){root.setGlassPane(previous);previous.setVisible(visible);}
    }
}
