package shed;

/** Compatibility entry for opening Source Control. */
final class ScmController {
    private final Texteditor editor;

    ScmController(Texteditor editor) { this.editor = editor; }

    String handle(String argument) {
        String command = argument == null ? "" : argument.strip();
        if (command.isEmpty() || command.equalsIgnoreCase("gui") || command.equalsIgnoreCase("open")
            || command.equalsIgnoreCase("git gui")) {
            return editor.treeGitController.handleGitCommand("changes");
        }
        return "Usage: :scm gui";
    }
}
