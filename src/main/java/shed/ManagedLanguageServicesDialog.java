package shed;

import javax.swing.JDialog;

/** Compatibility entry point for Settings and existing LSP commands. */
final class ManagedLanguageServicesDialog {
    static void showFor(Texteditor editor, ManagedLanguageSupportService service) { showFor(editor,service,null); }
    static void showFor(Texteditor editor, ManagedLanguageSupportService service, ManagedLanguageCatalog.Entry selected) {
        var dialog = new JDialog(editor,"Language Services",false);
        var panel = new ManagedLanguageServicesPanel(editor.lspController.languageServicesHost(),service,selected);
        dialog.setContentPane(panel);dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        KeyboardFocusSupport.installEscape(dialog.getRootPane(),dialog::dispose);
        dialog.addWindowListener(new java.awt.event.WindowAdapter(){
            @Override public void windowClosed(java.awt.event.WindowEvent event){panel.close();}
        });
        editor.editorUiController.prepareDialog(dialog,900,640);
        dialog.pack();dialog.setLocationRelativeTo(editor);dialog.setVisible(true);
    }
}
