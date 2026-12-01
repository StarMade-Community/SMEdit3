package smc.smedit.logic.script;

import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.sun.net.httpserver.HttpServer;

import smc.smedit.mods.IPluginCallback;

/** A download that stops sending data must not hang: it fails on a stall and stops on Cancel. */
class PythonDownloadTest {

    private final CountDownLatch release = new CountDownLatch(1);
    private HttpServer server;
    private String url;

    @TempDir
    Path tmp;

    @BeforeEach
    void startStallingServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/stall.jar", ex -> {
            ex.sendResponseHeaders(200, 1_000_000); // promises 1 MB...
            OutputStream out = ex.getResponseBody();
            out.write(new byte[4096]); // ...sends 4 KB, then goes quiet
            out.flush();
            try {
                release.await(); // until the test ends
            } catch (InterruptedException ignored) {
                // server stopping
            }
        });
        server.start();
        url = "http://127.0.0.1:" + server.getAddress().getPort() + "/stall.jar";
    }

    @AfterEach
    void stop() {
        release.countDown();
        server.stop(0);
        PythonRuntime.stallMillis = 60_000;
    }

    @Test
    void stalledDownloadFailsInsteadOfHanging() {
        PythonRuntime.stallMillis = 1_000;
        IOException e = assertTimeoutPreemptively(Duration.ofSeconds(10), () -> assertThrows(IOException.class,
                () -> PythonRuntime.fetch(PythonRuntime.client(), url, tmp.resolve("a.part"), callback(new AtomicBoolean()))));
        assertTrue(e.getMessage().contains("stopped"), e.getMessage());
    }

    @Test
    void cancelStopsABlockedDownload() throws Exception {
        AtomicBoolean cancel = new AtomicBoolean();
        Thread presser = new Thread(() -> {
            try {
                Thread.sleep(500);
            } catch (InterruptedException ignored) {
                // test ending
            }
            cancel.set(true); // user presses Cancel while the read is blocked
        });
        presser.start();
        String sha = assertTimeoutPreemptively(Duration.ofSeconds(10),
                () -> PythonRuntime.fetch(PythonRuntime.client(), url, tmp.resolve("b.part"), callback(cancel)));
        assertNull(sha, "cancel should return null, not a checksum");
        assertTrue(Files.size(tmp.resolve("b.part")) <= 4096);
    }

    private static IPluginCallback callback(AtomicBoolean cancel) {
        return new IPluginCallback() {
            @Override public void setStatus(String status) { }
            @Override public void startTask(int size) { }
            @Override public void workTask(int amnt) { }
            @Override public void endTask() { }
            @Override public boolean isPleaseCancel() { return cancel.get(); }
            @Override public void setErrorTitle(String title) { }
            @Override public void setErrorDescription(String desc) { }
            @Override public void setError(Throwable t) { }
        };
    }
}
