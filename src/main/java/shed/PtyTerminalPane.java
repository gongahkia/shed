package shed;

import com.jediterm.terminal.TextStyle;
import com.jediterm.terminal.TerminalColor;
import com.jediterm.terminal.emulator.ColorPalette;
import com.jediterm.terminal.emulator.ColorPaletteImpl;
import com.jediterm.terminal.model.JediTerminal;
import com.jediterm.terminal.ui.JediTermWidget;
import com.jediterm.terminal.ui.settings.DefaultSettingsProvider;
import com.pty4j.PtyProcess;
import com.pty4j.PtyProcessBuilder;
import java.awt.Color;
import java.awt.Font;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import javax.swing.JComponent;

final class PtyTerminalPane implements AutoCloseable {
    private static final int INITIAL_COLUMNS = 100;
    private static final int INITIAL_ROWS = 28;
    private static final double MINIMUM_TEXT_CONTRAST = 4.5;

    private final JediTermWidget widget;
    private final ShedTerminalSettingsProvider settingsProvider;
    private final PtyTerminalConnector connector;
    private final PtyProcess process;
    private final File workingDirectory;
    private final TerminalShellIntegrationTracker shellIntegration;
    private boolean closed;
    private AgentTerminalCommand agentCommand;
    private boolean humanUsed;

    private PtyTerminalPane(JediTermWidget widget, ShedTerminalSettingsProvider settingsProvider, PtyTerminalConnector connector, PtyProcess process, File workingDirectory,
                            TerminalShellIntegrationTracker shellIntegration) {
        this.widget = widget;
        this.settingsProvider = settingsProvider;
        this.connector = connector;
        this.process = process;
        this.workingDirectory = workingDirectory;
        this.shellIntegration = shellIntegration;
        widget.getTerminalPanel().addKeyListener(new java.awt.event.KeyAdapter(){@Override public void keyPressed(java.awt.event.KeyEvent event){humanUsed=true;}});
        widget.getTerminalPanel().addMouseListener(new java.awt.event.MouseAdapter(){@Override public void mousePressed(java.awt.event.MouseEvent event){humanUsed=true;}});
        widget.getTerminalPanel().putClientProperty(AgentTerminalInput.PROPERTY,agentInput());
    }

    /** Free typing by an approved agent: what it sends goes to the program as if typed, with the agent glow while it types. */
    private AgentTerminalInput agentInput(){
        return new AgentTerminalInput(){
            private AgentTerminalDecoration decoration;
            private javax.swing.Timer idle;
            public void send(String bytes){if(!closed&&process.isRunning())widget.getTerminalStarter().sendString(bytes,false);}
            public List<String> screen(){
                var buffer=widget.getTerminalTextBuffer();buffer.lock();
                try{
                    var rows=new java.util.ArrayList<String>(java.util.Arrays.asList(buffer.getScreenLines().split("\n",-1)));
                    rows.replaceAll(String::stripTrailing);while(!rows.isEmpty()&&rows.getLast().isEmpty())rows.removeLast();return rows;
                }finally{buffer.unlock();}
            }
            public boolean connected(){return !closed&&process.isRunning();}
            public boolean busy(){return agentCommand!=null&&!agentCommand.result().isDone();}
            public void activity(String agent,String phase){
                if(phase.isEmpty()){if(idle!=null)idle.restart();return;}
                if(decoration==null)decoration=new AgentTerminalDecoration(getComponent(),getInputComponent(),agent);
                decoration.phase(phase);
                if(idle==null){idle=new javax.swing.Timer(1500,e->{if(decoration!=null){decoration.close();decoration=null;}});idle.setRepeats(false);}
                idle.restart();
            }
        };
    }

    static PtyTerminalPane open(File workingDirectory, ConfigManager configManager, Font terminalFont) throws IOException {
        return open(workingDirectory, configManager, terminalFont, ShellCommand.interactiveCommand());
    }

    static PtyTerminalPane open(File workingDirectory, ConfigManager configManager, Font terminalFont, List<String> requestedCommand) throws IOException {
        return open(workingDirectory, configManager, terminalFont, requestedCommand, null);
    }

    static PtyTerminalPane open(File workingDirectory, ConfigManager configManager, Font terminalFont, List<String> requestedCommand,
                                Consumer<TerminalLinkResolver.Link> linkOpener) throws IOException {
        return open(workingDirectory, configManager, terminalFont, requestedCommand, linkOpener, null);
    }

    static PtyTerminalPane open(File workingDirectory, ConfigManager configManager, Font terminalFont, List<String> requestedCommand,
                                Consumer<TerminalLinkResolver.Link> linkOpener, TerminalLinkResolver.SourcePathMapper sourcePathMapper) throws IOException {
        return open(workingDirectory, configManager, terminalFont, requestedCommand, linkOpener, sourcePathMapper, Map.of());
    }

    static PtyTerminalPane open(File workingDirectory, ConfigManager configManager, Font terminalFont, List<String> requestedCommand,
                                Consumer<TerminalLinkResolver.Link> linkOpener, TerminalLinkResolver.SourcePathMapper sourcePathMapper,
                                Map<String, String> toolchainEnvironment) throws IOException {
        List<String> requested = validateCommand(requestedCommand);
        TerminalShellIntegration.Launch launch = TerminalShellIntegration.prepare(requested, configManager);
        List<String> command = launch.command();
        File cwd = normalizeDirectory(workingDirectory);
        Map<String, String> env = new HashMap<>(System.getenv());
        env.put("TERM", "xterm-256color");
        env.put("COLORTERM", "truecolor");
        env.putAll(launch.environment());
        if (toolchainEnvironment != null) env.putAll(toolchainEnvironment);
        if (isShell(command.getFirst())) {
            env.put("SHELL", command.getFirst());
        }

        PtyProcess process = new PtyProcessBuilder(command.toArray(new String[0]))
            .setDirectory(cwd.getAbsolutePath())
            .setEnvironment(env)
            .setInitialColumns(INITIAL_COLUMNS)
            .setInitialRows(INITIAL_ROWS)
            .setRedirectErrorStream(true)
            .start();

        PtyTerminalConnector connector = new PtyTerminalConnector(process, command, StandardCharsets.UTF_8);
        ShedTerminalSettingsProvider settingsProvider = new ShedTerminalSettingsProvider(configManager, terminalFont);
        JediTermWidget widget = new JediTermWidget(INITIAL_COLUMNS, INITIAL_ROWS, settingsProvider) {
            @Override protected void paintChildren(java.awt.Graphics graphics){super.paintChildren(graphics);AgentTerminalDecoration.paintGlow(this,graphics);}
            @Override protected com.jediterm.terminal.ui.TerminalPanel createTerminalPanel(
                    com.jediterm.terminal.ui.settings.SettingsProvider settings, com.jediterm.terminal.model.StyleState style,
                    com.jediterm.terminal.model.TerminalTextBuffer buffer) {
                return new AnimatedTerminalPanel(settings, buffer, style);
            }
        };
        ((AnimatedTerminalPanel) widget.getTerminalPanel()).setCursorColumnSupplier(() -> widget.getTypeAheadManager().getCursorX() - 1);
        widget.setTtyConnector(connector);
        TerminalShellIntegrationTracker shellIntegration = launch.enabled() ? new TerminalShellIntegrationTracker() : null;
        if (shellIntegration != null) widget.getTerminal().addCustomCommandListener(shellIntegration::accept);
        PtyTerminalPane pane = new PtyTerminalPane(widget, settingsProvider, connector, process, cwd, shellIntegration);
        if (linkOpener != null) {
            widget.addHyperlinkFilter(TerminalLinkResolver.create(pane::currentWorkingDirectory, linkOpener, sourcePathMapper));
        }
        widget.start();
        return pane;
    }

    JComponent getComponent() {
        return widget.getComponent();
    }

    JComponent getInputComponent() {
        return widget.getTerminalPanel();
    }

    boolean reusableForAgent(java.nio.file.Path directory,String shell){
        if(closed||humanUsed||!process.isRunning()||agentCommand==null||!agentCommand.result().isDone()||!connector.getCommandLine().getFirst().equals(shell))return false;
        String detected=detectedWorkingDirectory();
        return detected!=null&&java.nio.file.Path.of(detected).toAbsolutePath().normalize().equals(directory.toAbsolutePath().normalize());
    }
    java.util.concurrent.CompletableFuture<CommandResult> typeAgentCommand(List<String> argv,String agent,int timeoutSeconds){
        if(!javax.swing.SwingUtilities.isEventDispatchThread())throw new IllegalStateException("Terminal input belongs on the EDT");
        if(shellIntegration==null)throw new IllegalArgumentException("Enable terminal.shell.integration before agent command execution");
        if(agentCommand!=null&&!agentCommand.result().isDone())throw new IllegalStateException("Terminal is already controlled");
        String line=AgentTerminalCommand.quotedLine(connector.getCommandLine().getFirst(),argv);
        var decoration=new AgentTerminalDecoration(getComponent(),getInputComponent(),agent);
        var events=new java.util.concurrent.atomic.AtomicReference<Consumer<TerminalShellIntegrationTracker.Event>>();
        var output=new java.util.concurrent.atomic.AtomicReference<Consumer<String>>();
        var keys=new java.util.concurrent.atomic.AtomicReference<java.awt.KeyEventDispatcher>();
        agentCommand=new AgentTerminalCommand(new AgentTerminalCommand.Terminal(){
            public boolean ready(){return shellIntegration.currentDirectory()!=null;}
            public boolean connected(){return !closed&&process.isRunning();}
            public void send(String text){if(!closed)widget.getTerminalStarter().sendString(text,false);}
            public void activity(String value){decoration.phase(value);}
            public void pulse(){decoration.pulse();}
            public void release(){
                decoration.close();shellIntegration.removeListener(events.get());connector.removeReader(output.get());
                java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(keys.get());
            }
        },line,timeoutSeconds);
        var command=agentCommand;
        events.set(command::event);output.set(command::output);
        keys.set(event->{if(event.getID()==java.awt.event.KeyEvent.KEY_PRESSED&&javax.swing.SwingUtilities.isDescendingFrom(event.getComponent(),widget))command.cancel("Human took terminal control");return false;});
        shellIntegration.addListener(events.get());connector.addReader(output.get());
        java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(keys.get());
        return command.start();
    }
    void cancelAgentCommand(){if(agentCommand!=null)agentCommand.cancel("Agent terminal command cancelled");}

    void requestFocusInWindow() {
        widget.requestFocusInWindow();
    }

    void refreshAppearance(ConfigManager configManager, Font terminalFont) {
        settingsProvider.refresh(configManager, terminalFont);
        if (widget.getTerminal() instanceof JediTerminal terminal) {
            terminal.getStyleState().setDefaultStyle(settingsProvider.getDefaultStyle());
        }
        widget.getTerminalPanel().setFont(settingsProvider.getTerminalFont());
        widget.getTerminalPanel().revalidate();
        widget.repaint();
    }

    File getWorkingDirectory() {
        return workingDirectory;
    }

    boolean hasShellIntegration() {
        return shellIntegration != null;
    }

    List<TerminalShellIntegrationTracker.Event> shellIntegrationEvents() {
        return shellIntegration == null ? List.of() : shellIntegration.events();
    }

    String detectedWorkingDirectory() {
        return shellIntegration == null ? null : shellIntegration.currentDirectory();
    }

    java.nio.file.Path currentWorkingDirectory() {
        String detected = detectedWorkingDirectory();
        if (detected != null && !detected.isBlank()) {
            try {
                java.nio.file.Path path = java.nio.file.Path.of(detected);
                if (java.nio.file.Files.isDirectory(path)) {
                    return path.toRealPath();
                }
            } catch (IOException | RuntimeException ignored) {
            }
        }
        return workingDirectory.toPath();
    }

    boolean hasChildProcesses() {
        try {
            return ProcessHandle.of(process.pid()).map(shell -> {
                try (var children = shell.descendants()) {
                    return children.anyMatch(ProcessHandle::isAlive);
                }
            }).orElse(false);
        } catch (UnsupportedOperationException | SecurityException unavailable) {
            return false;
        }
    }

    void onExit(Runnable callback) {
        process.onExit().thenRun(callback);
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        cancelAgentCommand();
        closed = true;
        widget.stop();
        connector.close();
        if (process.isRunning()) {
            process.destroy();
        }
        widget.close();
    }

    private static File normalizeDirectory(File directory) {
        File candidate = directory == null ? new File(".") : directory;
        try {
            return candidate.getCanonicalFile();
        } catch (IOException ignored) {
            return candidate.getAbsoluteFile();
        }
    }

    private static List<String> validateCommand(List<String> command) throws IOException {
        List<String> values = command == null ? List.of() : List.copyOf(command);
        if (values.isEmpty()) throw new IOException("terminal command is required");
        for (String value : values) {
            if (value == null || value.isBlank() || value.indexOf('\0') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
                throw new IOException("terminal command contains an invalid argument");
            }
        }
        return values;
    }

    private static boolean isShell(String command) {
        String normalized = command == null ? "" : command.replace('\\', '/');
        int split = normalized.lastIndexOf('/');
        String name = (split < 0 ? normalized : normalized.substring(split + 1)).toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".exe")) name = name.substring(0, name.length() - 4);
        return switch (name) {
            case "bash", "zsh", "sh", "dash", "ksh", "mksh", "fish", "pwsh", "powershell", "cmd" -> true;
            default -> false;
        };
    }

    static final class ShedTerminalSettingsProvider extends DefaultSettingsProvider {
        private Font font;
        private float fontSize;
        private TerminalColor foreground;
        private TerminalColor background;
        private TextStyle defaultStyle;
        private TextStyle selectionColor;
        private ColorPalette colorPalette;

        ShedTerminalSettingsProvider(ConfigManager configManager, Font terminalFont) {
            refresh(configManager, terminalFont);
        }

        void refresh(ConfigManager configManager, Font terminalFont) {
            int size = terminalFont == null ? (configManager == null ? 14 : configManager.getTerminalFontSize()) : Math.round(terminalFont.getSize2D());
            String family = configManager == null ? "Monospaced" : configManager.getTerminalFontFamily();
            Font resolvedFont = terminalFont == null ? null : terminalFont.deriveFont(Font.PLAIN, (float) size);
            this.font = resolvedFont == null
                ? new Font(family == null || family.isBlank() ? "Monospaced" : family, Font.PLAIN, size)
                : resolvedFont;
            this.fontSize = size;
            Color bg = configManager == null ? Color.BLACK : configManager.getNormalColor();
            Color fg = ShedTerminalColorPalette.readableColor(configManager == null ? Color.WHITE : configManager.getEditorForeground(), bg);
            Color selection = configManager == null ? new Color(64, 96, 160) : configManager.getSelectionColor();
            this.foreground = toTerminalColor(fg);
            this.background = toTerminalColor(bg);
            this.defaultStyle = new TextStyle(foreground, background);
            this.selectionColor = new TextStyle(null, toTerminalColor(selection));
            this.colorPalette = new ShedTerminalColorPalette(configManager);
        }

        @Override
        public Font getTerminalFont() {
            return font;
        }

        @Override
        public float getTerminalFontSize() {
            return fontSize;
        }

        @Override
        public TerminalColor getDefaultForeground() {
            return foreground;
        }

        @Override
        public TerminalColor getDefaultBackground() {
            return background;
        }

        @Override
        public TextStyle getDefaultStyle() {
            return defaultStyle;
        }

        @Override
        public ColorPalette getTerminalColorPalette() {
            return colorPalette;
        }

        @Override
        public TextStyle getSelectionColor() {
            return selectionColor;
        }

        @Override
        public boolean audibleBell() {
            return false;
        }

        private static TerminalColor toTerminalColor(Color color) {
            return TerminalColor.rgb(color.getRed(), color.getGreen(), color.getBlue());
        }
    }

    private static final class ShedTerminalColorPalette extends ColorPalette {
        private final com.jediterm.core.Color[] colors;
        private final com.jediterm.core.Color[] foregroundColors;

        private ShedTerminalColorPalette(ConfigManager configManager) {
            Color[] themeAnsi = configManager == null ? null : configManager.getThemeAnsiColors();
            if (themeAnsi != null) {
                Color bg = configManager.getNormalColor();
                this.colors = new com.jediterm.core.Color[themeAnsi.length];
                this.foregroundColors = new com.jediterm.core.Color[themeAnsi.length];
                for (int index = 0; index < themeAnsi.length; index++) {
                    this.colors[index] = toCoreColor(themeAnsi[index]);
                    this.foregroundColors[index] = toCoreColor(readableColor(themeAnsi[index], bg));
                }
                return;
            }
            Color bg = configManager == null ? Color.BLACK : configManager.getNormalColor();
            Color fg = readableColor(configManager == null ? Color.WHITE : configManager.getEditorForeground(), bg);
            Color accent = configManager == null ? new Color(97, 175, 239) : configManager.getCaretColor();
            Color string = configManager == null ? new Color(152, 195, 121) : configManager.getSyntaxStringColor();
            // Mode backgrounds may all be identical; use Shed's semantic hues for ANSI text.
            Color yellow = configManager == null ? new Color(229, 192, 123) : new Color(0xA87808);
            Color red = configManager == null ? new Color(224, 108, 117) : new Color(0xCC4855);
            Color magenta = configManager == null ? new Color(198, 120, 221) : new Color(0x8B52C7);
            Color function = configManager == null ? new Color(86, 182, 194) : configManager.getSyntaxFunctionColor();
            this.colors = new com.jediterm.core.Color[] {
                toCoreColor(readableColor(blend(bg, fg, 0.55), bg)),
                toCoreColor(readableColor(red, bg)),
                toCoreColor(readableColor(string, bg)),
                toCoreColor(readableColor(yellow, bg)),
                toCoreColor(readableColor(accent, bg)),
                toCoreColor(readableColor(magenta, bg)),
                toCoreColor(readableColor(function, bg)),
                toCoreColor(readableColor(fg, bg)),
                toCoreColor(readableColor(blend(bg, fg, 0.80), bg)),
                toCoreColor(readableColor(brighten(red), bg)),
                toCoreColor(readableColor(brighten(string), bg)),
                toCoreColor(readableColor(brighten(yellow), bg)),
                toCoreColor(readableColor(brighten(accent), bg)),
                toCoreColor(readableColor(brighten(magenta), bg)),
                toCoreColor(readableColor(brighten(function), bg)),
                toCoreColor(readableColor(Color.WHITE, bg))
            };
            this.foregroundColors = colors;
        }

        @Override
        protected com.jediterm.core.Color getForegroundByColorIndex(int index) {
            return colorForIndex(index, true);
        }

        @Override
        protected com.jediterm.core.Color getBackgroundByColorIndex(int index) {
            return colorForIndex(index, false);
        }

        private com.jediterm.core.Color colorForIndex(int index, boolean foreground) {
            if (index >= 0 && index < colors.length) {
                return foreground ? foregroundColors[index] : colors[index];
            }
            TerminalColor terminalColor = TerminalColor.index(index);
            return foreground
                ? ColorPaletteImpl.XTERM_PALETTE.getForeground(terminalColor)
                : ColorPaletteImpl.XTERM_PALETTE.getBackground(terminalColor);
        }

        private static Color brighten(Color color) {
            return blend(color, Color.WHITE, 0.30);
        }

        private static Color readableColor(Color candidate, Color background) {
            if (AccessibilitySupport.contrastRatio(candidate, background) >= MINIMUM_TEXT_CONTRAST) {
                return candidate;
            }
            Color endpoint = AccessibilitySupport.contrastRatio(Color.WHITE, background)
                >= AccessibilitySupport.contrastRatio(Color.BLACK, background) ? Color.WHITE : Color.BLACK;
            for (int step = 1; step <= 100; step++) {
                Color adjusted = blend(candidate, endpoint, step / 100.0);
                if (AccessibilitySupport.contrastRatio(adjusted, background) >= MINIMUM_TEXT_CONTRAST) {
                    return adjusted;
                }
            }
            return endpoint;
        }

        private static Color blend(Color base, Color overlay, double ratio) {
            double inverse = 1.0 - ratio;
            int r = (int) Math.round(base.getRed() * inverse + overlay.getRed() * ratio);
            int g = (int) Math.round(base.getGreen() * inverse + overlay.getGreen() * ratio);
            int b = (int) Math.round(base.getBlue() * inverse + overlay.getBlue() * ratio);
            return new Color(clamp(r), clamp(g), clamp(b));
        }

        private static int clamp(int value) {
            return Math.max(0, Math.min(255, value));
        }

        private static com.jediterm.core.Color toCoreColor(Color color) {
            return new com.jediterm.core.Color(color.getRed(), color.getGreen(), color.getBlue());
        }
    }
}
