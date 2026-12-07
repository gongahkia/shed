package shed;

import java.util.Locale;
import java.util.Objects;

final class LocalPerformanceDiagnostics {
    private LocalPerformanceDiagnostics() { }

    static String overview(DiagnosticLog diagnostics, PerfService perf, boolean benchmarkReady) {
        return overview(diagnostics.inspect(1), perf, benchmarkReady);
    }

    static String overview(DiagnosticLog.Snapshot log, PerfService perf, boolean benchmarkReady) {
        Objects.requireNonNull(perf, "perf");
        StringBuilder report = new StringBuilder();
        report.append("Data scope: local only. Shed sends no diagnostic, usage, benchmark, or machine data.\n\n");
        report.append("Tool status:\n");
        report.append("Timing recorder: active; ").append(perf.sampleCount()).append(" sample(s) across ")
            .append(perf.metricCount()).append(" metric group(s)\n");
        report.append("Diagnostic log: ").append(statusLabel(log.status())).append("; ").append(log.entries())
            .append(" structured entr").append(log.entries() == 1 ? "y" : "ies");
        if (log.malformedEntries() > 0) {
            report.append("; ").append(log.malformedEntries()).append(" unreadable line(s)");
        }
        report.append("\nLog path: ").append(log.path()).append("\n");
        report.append("Workspace-index benchmark: ").append(benchmarkReady ? "ready" : "unavailable")
            .append(benchmarkReady ? " for the current workspace\n" : "; open a file-backed buffer or tree root\n");
        report.append("\nRecorded timings:\n").append(perf.timingDetails());
        report.append("\nBenchmark limits:\n");
        report.append("edit.input-to-paint measures a key press through Swing paint completion, not display scanout.\n\n");
        report.append("Timing p95 uses the latest 256 samples in each metric group.\n\n");
        report.append("The workspace benchmark measures one fresh index build and can replace the local index cache.\n\n");
        report.append("Timings and heap observations vary by JDK, storage, workspace, CPU load, and OS caches.\n");
        return report.toString();
    }

    static String diagnostics(DiagnosticLog diagnostics) {
        return diagnostics(diagnostics.inspect(20));
    }

    static String diagnostics(DiagnosticLog.Snapshot log) {
        StringBuilder report = new StringBuilder();
        report.append("Data scope: local only. Shed does not transmit these records or telemetry.\n");
        report.append("Log status: ").append(statusLabel(log.status())).append("\n");
        report.append("Path: ").append(log.path()).append("\n");
        report.append("Structured entries: ").append(log.entries()).append("\n");
        if (log.malformedEntries() > 0) {
            report.append("Unreadable lines: ").append(log.malformedEntries()).append("\n");
        }
        if (log.status() == DiagnosticLog.Status.MISSING) {
            report.append("\nNo local diagnostic log has been written.\n");
        } else if (log.status() == DiagnosticLog.Status.UNREADABLE) {
            report.append("\nShed could not read the local diagnostic log.\n");
        } else if (log.latestEntries().isEmpty()) {
            report.append("\nNo readable diagnostic entries.\n");
        } else {
            report.append("\nLatest entries (newest first):\n");
            for (DiagnosticLog.Entry entry : log.latestEntries()) {
                report.append("\n[").append(value(entry.timestamp(), "unknown time")).append("] ")
                    .append(value(entry.severity(), "ERROR")).append(" ").append(value(entry.subsystem(), "application"))
                    .append(": ").append(value(entry.context(), "no context")).append("\n");
                report.append("  Cause: ").append(value(entry.causeType(), "unknown"));
                if (!entry.causeMessage().isBlank()) {
                    report.append(": ").append(entry.causeMessage());
                }
                report.append("\n  Remediation: ").append(value(entry.remediation(), "docs/DIAGNOSTICS.md")).append("\n");
            }
        }
        report.append("\nLimit: the local log retains the newest records within 1 MiB; this view shows at most 20 entries.\n");
        return report.toString();
    }

    private static String statusLabel(DiagnosticLog.Status status) {
        return status == null ? "unknown" : status.name().toLowerCase(Locale.ROOT);
    }

    private static String value(String source, String fallback) {
        return source == null || source.isBlank() ? fallback : source;
    }
}
