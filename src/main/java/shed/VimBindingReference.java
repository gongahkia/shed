package shed;

import java.util.ArrayList;
import java.util.List;

/** Read-only descriptions of the mode handlers and pending commands in InputController. */
final class VimBindingReference {
    static final String SOURCE = "Vim built-in";
    static final List<KeymapOverlay.Binding> BINDINGS = bindings();

    private VimBindingReference() { }

    private static List<KeymapOverlay.Binding> bindings() {
        var result = new ArrayList<KeymapOverlay.Binding>();
        add(result, "normal", """
            i  Insert at cursor
            a / A  Insert after cursor / at end of line
            I  Insert at first nonblank character
            o / O  Open a line below / above and enter Insert
            v / V / Ctrl+V  Start visual character / line / block selection
            R  Enter Replace mode
            :  Open command prompt
            / / ?  Search forward / backward
            Esc / Ctrl+[  Clear pending command and extra cursors
            h / ←  Move left
            j / ↓  Move down
            k / ↑  Move up
            l / →  Move right
            w / b / e  Move by word start, backward start, or end
            W / B / E  Move by whitespace-delimited WORD
            ge / gE  Move to previous word / WORD end
            0 / ^ / $  Move to line start / first nonblank / line end
            g0 / g$ / g_  Move to line start / line end / last nonblank
            gj / gk  Move down / up by display line
            gg  Go to file start, or to a line with a count
            G  Go to file end, or to a line with a count
            { / }  Move to previous / next paragraph
            ( / )  Move to previous / next sentence
            % / {count}%  Match bracket / jump to file percentage
            H / M / L  Move to top / middle / bottom of screen
            f{char} / F{char}  Find character forward / backward
            t{char} / T{char}  Move just before / after target character
            ; / ,  Repeat character find in same / opposite direction
            Ctrl+O / Ctrl+I  Jump back / forward through locations
            g; / g,  Jump to previous / next change
            m{mark}  Set a mark
            '{mark} / `{mark}  Jump to mark's line / exact position
            zt / zz / zb  Scroll cursor line to top / middle / bottom
            Ctrl+D / Ctrl+U  Scroll half page down / up
            Ctrl+F / Ctrl+B  Scroll full page down / up
            Ctrl+E / Ctrl+Y  Scroll one line down / up
            {count}{command}  Repeat a supported motion or command
            yy  Yank line
            dd  Delete line
            cc  Change line
            dw / cw / yw  Delete / change / yank word
            d{motion} / c{motion} / y{motion}  Delete / change / yank through a motion
            di{object} / ci{object} / yi{object}  Delete / change / yank inside a text object
            da{object} / ca{object} / ya{object}  Delete / change / yank around a text object
            D / C / Y  Delete / change / yank to end of line
            x / X  Delete character under / before cursor
            s / S  Change character / change whole line
            r{char}  Replace character under cursor
            p / P  Paste after / before cursor
            "{register}{command}  Use an explicit register
            u / Ctrl+R  Undo / redo
            .  Repeat last command
            J / gJ  Join lines with / without a space
            gq  Format paragraph
            >> / << / ==  Indent / dedent / auto-indent line
            gcc / gc{motion}  Toggle commenting for line / motion
            cs{old}{new}  Change surrounding delimiters
            ds{delimiter}  Delete surrounding delimiters
            ys{motion}{delimiter}  Surround text selected by motion
            q{a-z} / q{A-Z}  Record / append a macro
            q  Stop macro recording
            @{register} / @@  Play a macro / replay the last macro
            n / N  Go to next / previous search match
            * / #  Search forward / backward for word under cursor
            Ctrl+W h  Focus pane to the left
            Ctrl+W j  Focus pane below
            Ctrl+W k  Focus pane above
            Ctrl+W l  Focus pane to the right
            Ctrl+W s  Split pane below
            Ctrl+W v  Split pane to the right
            Ctrl+W c  Close pane
            Ctrl+W w  Cycle panes
            Ctrl+W =  Equalize pane sizes
            Ctrl+W + / Ctrl+W >  Grow active pane
            Ctrl+W - / Ctrl+W <  Shrink active pane
            za / zM / zR  Toggle fold / fold all / unfold all
            Tab / Shift+Tab  Toggle fold / cycle all folds in Markdown
            [[ / ]]  Previous / next Markdown heading
            [{1–6} / ]{1–6}  Previous / next Markdown heading at level
            >> / <<  Promote / demote Markdown heading at cursor
            >r / <r  Promote / demote Markdown heading subtree
            gf  Follow Markdown link or go to file under cursor
            gx  Open URL under cursor
            gO  Show outline
            gv  Restore last visual selection
            Ctrl+P  Find file
            Ctrl+N  Show completion status
            Ctrl+G  Show file information
            Ctrl+Shift+D  Add cursor at next matching selection
            Alt+J / Shift+Alt+K  Add cursor below
            Alt+K / Shift+Alt+J  Add cursor above
            Enter / o  Open selected item in Quickfix, tree, or Git buffer
            """);
        add(result, "insert", """
            Esc / Ctrl+[  Return to Normal mode
            Ctrl+W / Ctrl+U  Delete preceding word / text to beginning of line
            Ctrl+O  Run one Normal command and return to Insert
            Ctrl+J  Expand snippet or complete Markdown fence language
            Ctrl+N  Open completion
            Tab / Shift+Tab  Move to next / previous active snippet placeholder
            ↓ / Ctrl+N  Select next completion
            ↑ / Ctrl+P  Select previous completion
            Tab / Enter  Accept selected completion
            Esc  Dismiss completion
            F6  Focus the completion list
            Tab / Shift+Tab  Move to next / previous Markdown table cell
            Enter  Insert newline, with indentation or Markdown continuation
            Backspace / Delete  Delete backward / forward
            Tab  Insert tab or spaces according to indentation settings
            Printable text  Insert text, with auto-pairs when enabled
            """);
        add(result, "visual", """
            Esc / Ctrl+[  Clear selection and return to Normal
            h / j / k / l or arrows  Extend selection left / down / up / right
            w / b / e  Extend selection by word
            0 / $  Extend selection to line start / end
            o  Move caret to the other end of selection
            y  Yank selection
            d / x  Delete selection
            c  Delete selection and enter Insert
            p / P  Paste over selection
            > / < / =  Indent / dedent / auto-indent selection
            ~ / U / u  Toggle case / uppercase / lowercase selection
            J  Join selected lines
            gc  Toggle comments on selection
            S{delimiter}  Surround selection
            Ctrl+D  Add cursor at next match of selection
            """);
        add(result, "replace", """
            Esc / Ctrl+[  Return to Normal mode
            Printable text  Overwrite character at cursor
            """);
        add(result, "command", """
            Enter  Execute command
            Esc  Cancel command
            ↑ / ↓  Browse command history
            Ctrl+R  Search command history
            Tab  Accept path suggestion or complete command
            ← / →  Move prompt cursor
            Backspace  Delete preceding character
            Ctrl/Cmd+V  Paste into prompt
            """);
        add(result, "search", """
            Enter  Run search
            Esc / Ctrl+[  Cancel search and restore cursor
            ↑ / ↓  Browse search history
            Backspace  Delete preceding character
            Printable text  Update search pattern and preview
            """);
        return List.copyOf(result);
    }

    private static void add(List<KeymapOverlay.Binding> bindings, String scope, String entries) {
        entries.lines().forEach(entry -> {
            int separator = entry.indexOf("  ");
            bindings.add(new KeymapOverlay.Binding(null, scope, entry.substring(0, separator),
                entry.substring(separator + 2), SOURCE, "Built-in"));
        });
    }
}
