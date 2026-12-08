package shed;

import java.util.function.Supplier;

/** One Workspace Symbols result; shared by the palette popup and the language-service search. */
record WorkspaceSymbolRow(String name, String kind, String path, int line, Supplier<String> jump) {
    String[] cells() { return new String[] {name, kind, path, Integer.toString(line)}; }
}
