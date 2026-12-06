package shed;

import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.EventQueue;
import java.awt.FlowLayout;
import java.awt.KeyboardFocusManager;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import javax.swing.*;
import shed.TerminalController.WorkbenchSession;
import shed.TerminalTabModel.Tab;

/** Owns the terminal tabs and moves their shared surface between the dock and an owned window. */
final class WorkbenchTerminal {
    private final Texteditor editor;
    private final TerminalTabModel<WorkbenchSession> sessions = new TerminalTabModel<>();
    private JPanel surface;
    private JPanel content;
    private WorkbenchTabStrip<Long> tabs;
    private JButton placement;
    private JButton hide;
    private JDialog popup;

    WorkbenchTerminal(Texteditor editor) {
        this.editor = editor;
    }

    Tab<WorkbenchSession> activeTab() { return sessions.active(); }

    PtyTerminalPane session() {
        var tab = activeTab();
        return tab == null ? null : tab.session().terminal();
    }

    JDialog popup() { return popup; }

    void addSession(WorkbenchSession session) {
        if (surface == null) buildSurface();
        install(sessions.add(session));
        focus();
    }

    boolean replaceSession(Tab<WorkbenchSession> expected, WorkbenchSession session) {
        var replacement = sessions.replace(expected, session);
        if (replacement == null) return false;
        var previous = expected.session().terminal();
        content.remove(previous.getComponent());
        install(replacement);
        previous.close();
        focus();
        return true;
    }

    private void install(Tab<WorkbenchSession> tab) {
        var terminal = tab.session().terminal();
        content.add(terminal.getComponent(), cardName(tab));
        refreshTabs();
        terminal.onExit(() -> SwingUtilities.invokeLater(() -> removeTab(tab, false)));
    }

    private void buildSurface() {
        surface = new JPanel(new BorderLayout());
        surface.setName("terminal.surface");
        content = new JPanel(new CardLayout());
        surface.add(content, BorderLayout.CENTER);
        var header = new JPanel(new BorderLayout());
        tabs = new WorkbenchTabStrip<Long>(editor.configManager, "terminal.tabs", "Terminal tabs",
                "Drag tabs to reorder them. Left and Right switch terminals. Enter focuses the shell. Delete closes the selected terminal.") {
            @Override protected void activateTab(Long id) {
                if (sessions.select(id)) refreshTabs();
                if (EventQueue.getCurrentEvent() instanceof MouseEvent) focus();
            }

            @Override protected void closeTab(Long id) { closeTerminalTab(id); }

            @Override protected void moveTab(Long id, int index) {
                if (sessions.move(id, index)) refreshTabs();
            }

            @Override protected void focusContent() { focus(); }
            @Override protected void tabMotionFinished() { hideWhenEmpty(); }
        };
        header.add(tabs, BorderLayout.CENTER);
        var actions = new JPanel(new FlowLayout(FlowLayout.TRAILING, WorkbenchStyle.px(4), WorkbenchStyle.px(3)));
        var add = FlatWorkbenchControls.button(null, WorkbenchIcons.ADD);
        add.setName("terminal.new");
        add.setToolTipText("New Terminal");
        AccessibilitySupport.describe(add, "New Terminal", "Open a new terminal tab.");
        add.addActionListener(event -> editor.showMessage(editor.terminalController.newWorkbenchTerminal()));
        actions.add(add);
        var shell = FlatWorkbenchControls.button("Default Shell…");
        shell.setName("terminal.defaultShell");
        shell.setToolTipText("Switch the selected terminal and choose the default for new sessions");
        shell.addActionListener(event -> showShellChoices(shell));
        actions.add(shell);
        placement = FlatWorkbenchControls.button("Pop Out", WorkbenchIcons.DETACH);
        placement.addActionListener(event -> {
            if (popup == null) showPopup();
            else showDock();
        });
        actions.add(placement);
        hide = FlatWorkbenchControls.button(null, WorkbenchIcons.CLOSE);
        hide.setName("terminal.hide");
        hide.setToolTipText("Hide Terminal");
        AccessibilitySupport.describe(hide, "Hide Terminal", "Hide the dock and keep its terminals running.");
        hide.addActionListener(event -> {
            editor.workbenchDocks.showBottom(false);
            editor.requestActivePaneFocus();
        });
        actions.add(hide);
        header.add(actions, BorderLayout.EAST);
        surface.add(header, BorderLayout.NORTH);
        editor.editorUiController.applyUiTheme(header);
        editor.editorUiController.applyUiFont(header);
        tabs.applyTabAppearance(editor.resolveUiFont());
    }

    private void refreshTabs() {
        var active = activeTab();
        var entries = sessions.tabs().stream().map(tab -> {
            String label = tab.session().title() + " " + tab.id();
            return new WorkbenchTabStrip.Entry<>(tab.id(), label, tab.session().terminal().getWorkingDirectory().getPath(), false, false);
        }).toList();
        tabs.updateTabs(entries, active == null ? null : active.id(), "", 0, !editor.closingDown);
        if (active != null) ((CardLayout) content.getLayout()).show(content, cardName(active));
    }

    private static String cardName(Tab<WorkbenchSession> tab) {
        return Long.toString(tab.id());
    }

    boolean confirmShellSwitch() {
        return confirm("Switch Terminal Shell", "Switch Shell");
    }

    private boolean confirm(String title, String action) {
        Object[] actions = {action, "Cancel"};
        return JOptionPane.showOptionDialog(surface, "A process is running in this terminal. Ending the session may interrupt it.",
            title, JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null, actions, actions[1]) == 0;
    }

    private void closeTerminalTab(long id) {
        var tab = sessions.find(id);
        if (tab == null) return;
        if (tab.session().terminal().hasChildProcesses() && !confirm("Close Terminal", "Close Terminal")) return;
        removeTab(tab, true);
    }

    private void showShellChoices(JButton anchor) {
        var profiles = BuiltInTerminalProfiles.detect();
        String configured = editor.configManager.getTerminalDefaultProfile();
        var selected = BuiltInTerminalProfiles.resolve(configured, profiles);
        String current = selected == null ? configured : "builtin:" + selected.id();
        var target = activeTab();
        var menu = new PopupMotion.Menu(editor.getRootPane());
        var group = new ButtonGroup();
        for (String value : BuiltInTerminalProfiles.settingChoices(current, profiles)) {
            var profile = BuiltInTerminalProfiles.resolve(value, profiles);
            String label = BuiltInTerminalProfiles.settingLabel(value, profiles);
            var item = new JRadioButtonMenuItem(label, current.equalsIgnoreCase(value));
            item.setEnabled("system".equalsIgnoreCase(value) || profile != null);
            if (profile != null) item.setToolTipText(profile.command().getFirst());
            item.addActionListener(event -> {
                if (target == activeTab()) editor.showMessage(editor.terminalController.changeWorkbenchShell(value, profile));
                focus();
            });
            group.add(item);
            menu.add(item);
        }
        editor.editorUiController.applyUiTheme(menu);
        editor.editorUiController.applyUiFont(menu);
        menu.show(anchor, 0, popup == null ? -menu.getPreferredSize().height : anchor.getHeight());
    }

    void showDock() {
        if (session() == null) return;
        JDialog previous = popup;
        popup = null;
        placement.setText("Pop Out");
        placement.setIcon(WorkbenchIcons.DETACH);
        hide.setVisible(true);
        if (surface.getParent() != editor.toolWindowHost) editor.toolWindowHost.installTerminalDock(surface);
        if (previous != null) previous.dispose();
        if (!editor.workbenchDocks.bottomVisible()) editor.workbenchDocks.showBottom(true);
        focus();
    }

    void showPopup() {
        if (session() == null) return;
        if (popup == null) {
            editor.workbenchDocks.showBottom(false);
            popup = new JDialog(editor, "Terminal", false);
            popup.setName("terminal.dialog");
            popup.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            popup.setContentPane(PopupMotion.panel(editor.getRootPane(), new BorderLayout()));
            popup.add(surface);
            popup.addWindowListener(new WindowAdapter() {
                @Override public void windowClosing(WindowEvent event) {
                    if (event.getWindow() == popup) showDock();
                }
            });
            placement.setText("Dock");
            placement.setIcon(null);
            hide.setVisible(false);
            editor.editorUiController.prepareDialog(popup, 920, 540);
            popup.pack();
            popup.setLocationRelativeTo(editor);
        }
        popup.setVisible(true);
        popup.toFront();
        focus();
    }

    void refreshAppearance() {
        if (tabs == null) return;
        tabs.applyTabAppearance(editor.resolveUiFont());
        var font = editor.resolveTerminalFont();
        for (var tab : sessions.tabs()) tab.session().terminal().refreshAppearance(editor.configManager, font);
        hideWhenEmpty();
    }

    void refreshDensity() {
        if (tabs == null) return;
        tabs.refreshDensity();
        hideWhenEmpty();
    }

    private void focus() {
        PtyTerminalPane current = session();
        if (current == null) return;
        SwingUtilities.invokeLater(() -> {
            if (current == session() && current.getComponent().isShowing()) current.requestFocusInWindow();
        });
    }

    private void removeTab(Tab<WorkbenchSession> tab, boolean explicit) {
        boolean active = tab == activeTab();
        boolean focused = hasFocus();
        if (!sessions.remove(tab)) return;
        var terminal = tab.session().terminal();
        content.remove(terminal.getComponent());
        terminal.close();
        refreshTabs();
        if (session() == null) {
            if (explicit || focused) editor.requestActivePaneFocus();
            hideWhenEmpty();
        } else if (active && (explicit || focused)) focus();
    }

    private void hideWhenEmpty() {
        if (tabs != null && session() == null && !tabs.animatingTabs()) disposeSurface();
    }

    void close() {
        if (surface == null) return;
        boolean focused = hasFocus();
        var previous = sessions.clear();
        disposeSurface();
        for (var tab : previous) tab.session().terminal().close();
        if (focused && !editor.closingDown && editor.isDisplayable()) editor.requestActivePaneFocus();
    }

    private boolean hasFocus() {
        var focused = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return focused != null && surface != null && SwingUtilities.isDescendingFrom(focused, surface);
    }

    private void disposeSurface() {
        if (editor.toolWindowHost != null) editor.workbenchDocks.showBottom(false);
        if (surface.getParent() != null) {
            var parent = surface.getParent();
            parent.remove(surface);
            parent.revalidate();
            parent.repaint();
        }
        if (popup != null) {
            popup.dispose();
            popup = null;
        }
        surface = null;
        content = null;
        tabs = null;
        placement = null;
        hide = null;
    }
}
