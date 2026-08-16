package com.whatsflow.campaign;

import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.TestWatcher;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Collects CAM-* results and writes Markdown + JSON reports under target/campaign-test-report.
 */
public class CampaignTestReporter implements TestWatcher, BeforeAllCallback, AfterAllCallback {

    private static final List<Row> ROWS = new CopyOnWriteArrayList<>();
    private static Instant started;

    record Row(String id, String displayName, String status, String detail, long millis) {}

    @Override
    public void beforeAll(ExtensionContext context) {
        started = Instant.now();
    }

    @Override
    public void testSuccessful(ExtensionContext context) {
        ROWS.add(new Row(camId(context), context.getDisplayName(), "PASSED", "", 0));
    }

    @Override
    public void testFailed(ExtensionContext context, Throwable cause) {
        ROWS.add(new Row(camId(context), context.getDisplayName(), "FAILED",
                cause == null ? "" : cause.getMessage(), 0));
    }

    @Override
    public void testAborted(ExtensionContext context, Throwable cause) {
        ROWS.add(new Row(camId(context), context.getDisplayName(), "SKIPPED",
                cause == null ? "" : cause.getMessage(), 0));
    }

    @Override
    public void testDisabled(ExtensionContext context, Optional<String> reason) {
        ROWS.add(new Row(camId(context), context.getDisplayName(), "DISABLED",
                reason.orElse(""), 0));
    }

    @Override
    public void afterAll(ExtensionContext context) throws Exception {
        writeReports();
    }

    private String camId(ExtensionContext ctx) {
        String name = ctx.getDisplayName();
        if (name.startsWith("CAM-")) {
            int sp = name.indexOf(' ');
            return sp > 0 ? name.substring(0, sp) : name.replace("()", "");
        }
        return ctx.getRequiredTestMethod().getName();
    }

    private void writeReports() throws IOException {
        Path dir = Path.of("target", "campaign-test-report");
        Files.createDirectories(dir);
        long passed = ROWS.stream().filter(r -> "PASSED".equals(r.status)).count();
        long failed = ROWS.stream().filter(r -> "FAILED".equals(r.status)).count();
        long skipped = ROWS.stream().filter(r -> "SKIPPED".equals(r.status) || "DISABLED".equals(r.status)).count();

        StringBuilder md = new StringBuilder();
        md.append("# WhatsFlow Campaign Automated Test Report\n\n");
        md.append("- Started: ").append(started).append('\n');
        md.append("- Finished: ").append(Instant.now()).append('\n');
        md.append("- Passed: **").append(passed).append("**\n");
        md.append("- Failed: **").append(failed).append("**\n");
        md.append("- Skipped/Disabled: **").append(skipped).append("**\n");
        md.append("- Total recorded: **").append(ROWS.size()).append("**\n\n");
        md.append("| ID | Test | Status | Detail |\n|---|---|---|---|\n");
        for (Row r : new ArrayList<>(ROWS)) {
            md.append("| ").append(r.id).append(" | ").append(r.displayName.replace("|", "/"))
                    .append(" | ").append(r.status).append(" | ")
                    .append(r.detail == null ? "" : r.detail.replace("|", "/")).append(" |\n");
        }
        Files.writeString(dir.resolve("CAMPAIGN-TEST-REPORT.md"), md.toString());

        StringBuilder json = new StringBuilder("{\"passed\":").append(passed)
                .append(",\"failed\":").append(failed)
                .append(",\"skipped\":").append(skipped)
                .append(",\"results\":[");
        for (int i = 0; i < ROWS.size(); i++) {
            Row r = ROWS.get(i);
            if (i > 0) json.append(',');
            json.append("{\"id\":\"").append(esc(r.id)).append("\",\"name\":\"")
                    .append(esc(r.displayName)).append("\",\"status\":\"").append(r.status)
                    .append("\",\"detail\":\"").append(esc(r.detail)).append("\"}");
        }
        json.append("]}");
        Files.writeString(dir.resolve("CAMPAIGN-TEST-REPORT.json"), json.toString());

        // Also publish under docs for convenience
        Path docs = Path.of("..", "..", "..", "docs");
        if (Files.isDirectory(Path.of("docs"))) {
            docs = Path.of("docs");
        } else if (Files.isDirectory(Path.of("../../../docs"))) {
            docs = Path.of("../../../docs");
        }
        try {
            Path docsDir = Path.of("docs");
            if (!Files.isDirectory(docsDir)) {
                // when cwd is apps/api
                docsDir = Path.of("../../docs");
            }
            if (Files.isDirectory(docsDir) || Files.isDirectory(docsDir.getParent())) {
                Files.createDirectories(docsDir);
                Files.writeString(docsDir.resolve("CAMPAIGN-TEST-REPORT.md"), md.toString());
            }
        } catch (Exception ignored) {
            // report under target is primary
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}
