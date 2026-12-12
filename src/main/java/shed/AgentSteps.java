package shed;

import java.awt.Point;
import java.awt.Rectangle;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.Timer;

/**
 * A short run of visible steps an agent action takes in Shed's own controls: move the pointer to a control, type into
 * a field, wait for a panel, press a button. Steps run on the EDT from a timer, one at a time, so a modal confirmation
 * shown by a step can never be re-entered. Subclasses queue steps, then call start().
 */
abstract class AgentSteps {
    static final long STEP_TIMEOUT_NS = 15_000_000_000L;
    /** One step; called repeatedly until it returns true. */
    interface Step { boolean run(); }

    final Texteditor editor;
    final AgentUiPresentation presence;
    final String agent;
    final boolean motion;
    private final Consumer<String> done;
    final ArrayDeque<Step> steps = new ArrayDeque<>();
    final List<String> notes = new ArrayList<>();
    private Timer timer;
    private long stepStarted;
    long stepTimeout = STEP_TIMEOUT_NS;
    private boolean inStep, finished;
    private String failure;

    AgentSteps(Texteditor editor, String agent, boolean motion, Consumer<String> done) {
        this.editor = editor; this.presence = editor.agentPresence(); this.agent = agent; this.motion = motion; this.done = done;
    }

    /** What the run timed out waiting for, for its error message. */
    abstract String surface();

    private AgentWindowTidy tidy;

    void start() {
        tidy = new AgentWindowTidy(editor);
        timer = new Timer(motion ? 40 : 1, event -> tick());
        stepStarted = System.nanoTime();
        timer.start();
    }

    private void tick() {
        if (finished || inStep) return;
        if (steps.isEmpty()) { finish(null); return; }
        if (System.nanoTime() - stepStarted > stepTimeout) { finish("Error: " + surface() + " did not respond in time"); return; }
        boolean complete;
        inStep = true;
        try { complete = steps.peek().run(); }
        catch (RuntimeException error) { failure = "Error: " + (error.getMessage() == null ? "the action failed" : error.getMessage()); complete = true; }
        finally { inStep = false; }
        if (failure != null) { finish(failure); return; }
        if (complete) { steps.poll(); stepStarted = System.nanoTime(); stepTimeout = STEP_TIMEOUT_NS; }
    }

    void finish(String error) {
        if (finished) return;
        finished = true;
        if (timer != null) timer.stop();
        presence.settle();
        finished(error);
        done.accept(error != null ? error : notes.isEmpty() ? "Done" : String.join("; ", notes));
        if (tidy != null) tidy.tidy();
    }

    /** Called once before the outcome is reported; error is null on success. */
    void finished(String error) { }

    void fail(String text) { failure = "Error: " + text; }
    void then(Step step) { steps.add(step); }
    /** Waits for condition, then moves on. */
    void await(BooleanSupplier condition) { then(condition::getAsBoolean); }
    void pause(long millis) {
        long[] until = {-1};
        then(() -> { if (!motion) return true; if (until[0] < 0) until[0] = System.nanoTime() + millis * 1_000_000L; return System.nanoTime() >= until[0]; });
    }
    /** Moves the pointer to component, or to area within it, and lets it rest there briefly. */
    void point(java.util.function.Supplier<? extends JComponent> component, java.util.function.Function<JComponent, Rectangle> area) {
        then(() -> {
            JComponent target = component.get();
            if (target == null || !target.isShowing()) return true;
            var bounds = area == null ? new Rectangle(0, 0, target.getWidth(), target.getHeight()) : area.apply(target);
            if (bounds == null) bounds = new Rectangle(0, 0, target.getWidth(), target.getHeight());
            target.scrollRectToVisible(bounds);
            presence.glideTo(target, new Point((int) bounds.getCenterX(), (int) bounds.getCenterY()), agent, motion, "writing");
            return true;
        });
        await(() -> presence.arrived(motion ? 160 : 60));
    }
    /** Types text into field a few characters at a time, replacing what was there. */
    void type(java.util.function.Supplier<? extends javax.swing.text.JTextComponent> field, String text) { type(field, () -> text); }
    /** As type(field, text), with text read when typing starts (for text an earlier step finds). */
    void type(java.util.function.Supplier<? extends javax.swing.text.JTextComponent> field, java.util.function.Supplier<String> source) {
        int[] typed = {-1};
        then(() -> {
            String text = source.get() == null ? "" : source.get();
            var target = field.get();
            if (target == null) { fail("The field is unavailable"); return true; }
            if (typed[0] < 0) { target.requestFocusInWindow(); target.setText(""); typed[0] = 0; }
            int next = motion ? Math.min(text.length(), typed[0] + Math.max(1, text.length() / 60)) : text.length();
            if (next < text.length() && Character.isLowSurrogate(text.charAt(next))) next++;
            typed[0] = next;
            target.setText(text.substring(0, next));
            presence.frame(1, true);
            presence.activity("writing", text.isEmpty() ? 1 : next / (double) text.length());
            return next >= text.length();
        });
    }
}
