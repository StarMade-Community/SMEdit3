package smc.smedit.ui;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Arrays;

import org.junit.jupiter.api.Test;

class BugReportTest {

    @Test
    void issueUrlPrefillsFormFields() {
        String url = BugReport.issueUrl(new IllegalStateException("boom & bust"));
        URI.create(url); // must be a valid URI
        assertTrue(url.startsWith(BugReport.REPO + "/issues/new?template=bug_report.yml&"));
        assertTrue(url.contains("&title=Crash%3A%20java.lang.IllegalStateException%3A%20boom%20%26%20bust"));
        assertTrue(url.contains("&logs="));
        assertTrue(url.contains("&environment=SMEdit%3A%20"));
        assertFalse(url.contains("+"));
    }

    @Test
    void plainReportHasNoCrashFields() {
        String url = BugReport.issueUrl(null);
        assertFalse(url.contains("title="));
        assertFalse(url.contains("logs="));
    }

    @Test
    void stackTraceIsTruncated() {
        Throwable deep = new RuntimeException("x");
        StackTraceElement e = new StackTraceElement("C", "m", "C.java", 1);
        StackTraceElement[] st = new StackTraceElement[100];
        Arrays.fill(st, e);
        deep.setStackTrace(st);
        String s = BugReport.stackTrace(deep, 40);
        assertTrue(s.split("\n").length == 41);
        assertTrue(s.endsWith("(61 more lines in the log)"));
    }
}
