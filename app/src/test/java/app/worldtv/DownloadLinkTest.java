package app.worldtv;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.concurrent.atomic.AtomicInteger;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

import static org.junit.Assert.*;

/**
 * A list downloaded from a link (Http.download) comes the way the link asks for: one asked for over https is never
 * taken over plain http, wherever the server sends it; one asked for over http may move on to http.
 */
public class DownloadLinkTest {
    /** Served over plain http, counting the requests. */
    private static ServerSocket plain(AtomicInteger asked) throws IOException {
        return TestServer.start(r -> {
            asked.incrementAndGet();
            if (r.path.equals("/moved")) return TestServer.reply(302, "Location: /list.json\r\n", "");
            return TestServer.reply(200, "Content-Type: application/json\r\n", "[\"plain\"]");
        });
    }

    @Test
    public void aLinkAskedForOverHttpMayMoveOnOverHttp() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        try (ServerSocket server = plain(asked)) {
            File f = new File(Fakes.tempDir(), "list.json");
            assertTrue(Http.download("http://127.0.0.1:" + server.getLocalPort() + "/moved", f, false));
            assertEquals("[\"plain\"]", Fakes.read(f));
            assertEquals(2, asked.get());
        }
    }

    @Test
    public void aLinkAskedForOverHttpsIsNeverTakenOverHttp() throws Exception {
        AtomicInteger asked = new AtomicInteger();
        File dir = Fakes.tempDir();
        SSLContext tls = tls(dir);
        SSLSocketFactory was = HttpsURLConnection.getDefaultSSLSocketFactory();
        HttpsURLConnection.setDefaultSSLSocketFactory(tls.getSocketFactory()); // trusts the test's own server
        try (ServerSocket server = plain(asked);
             ServerSocket secure = tls.getServerSocketFactory().createServerSocket(0, 8, InetAddress.getLoopbackAddress())) {
            String toHttp = "http://127.0.0.1:" + server.getLocalPort() + "/list.json";
            TestServer.start(secure, r -> r.path.equals("/moved")
                    ? TestServer.reply(302, "Location: " + toHttp + "\r\n", "")
                    : TestServer.reply(200, "Content-Type: application/json\r\n", "[\"secure\"]"), Runnable::run);
            String https = "https://127.0.0.1:" + secure.getLocalPort();

            // The server itself works over https…
            File f = new File(dir, "list.json");
            assertTrue(Http.download(https + "/list.json", f, false));
            assertEquals("[\"secure\"]", Fakes.read(f));

            // …but where it sends the list on over http, the list isn't taken.
            File moved = new File(dir, "moved.json");
            try {
                Http.download(https + "/moved", moved, false);
                fail("an https link was taken over http");
            } catch (IOException expected) {
                assertEquals("Refusing redirect downgrade to http", expected.getMessage());
            }
            assertFalse(moved.exists());
            // The same for what is read straight into memory (a playlist, the station directory, a logo).
            assertEquals("[\"secure\"]", Http.getString(https + "/list.json"));
            try {
                Http.getString(https + "/moved");
                fail("an https link was read over http");
            } catch (IOException expected) {
                assertEquals("Refusing redirect downgrade to http", expected.getMessage());
            }
            try {
                Http.open(https + "/moved").disconnect();
                fail("an https link was opened over http");
            } catch (IOException expected) {
                assertEquals("Refusing redirect downgrade to http", expected.getMessage());
            }
            assertEquals("asked for over http", 0, asked.get());
        } finally {
            HttpsURLConnection.setDefaultSSLSocketFactory(was);
        }
    }

    /**
     * TLS with a key made for the test by the JDK's keytool, for 127.0.0.1, which the same context trusts. The JVM
     * running the tests has no other way to make one.
     */
    private static SSLContext tls(File dir) throws Exception {
        File store = new File(dir, "test.p12");
        String keytool = new File(System.getProperty("java.home"), "bin/keytool").getPath();
        Process p = new ProcessBuilder(keytool, "-genkeypair", "-alias", "test", "-keyalg", "RSA", "-keysize", "2048",
                "-dname", "CN=127.0.0.1", "-ext", "SAN=ip:127.0.0.1", "-validity", "2", "-storetype", "PKCS12",
                "-keystore", store.getPath(), "-storepass", "secret", "-keypass", "secret")
                .redirectErrorStream(true).start();
        String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals("keytool: " + said, 0, p.waitFor());
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (InputStream in = new FileInputStream(store)) {
            keys.load(in, "secret".toCharArray());
        }
        KeyManagerFactory km = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        km.init(keys, "secret".toCharArray());
        TrustManagerFactory tm = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tm.init(keys);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(km.getKeyManagers(), tm.getTrustManagers(), null);
        return context;
    }
}
