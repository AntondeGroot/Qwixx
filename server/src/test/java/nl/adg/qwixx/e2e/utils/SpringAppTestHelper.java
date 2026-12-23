package nl.adg.qwixx.e2e.utils;

import java.io.File;
import java.nio.file.Path;
import nl.adg.qwixx.QwixxApplication;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;

public class SpringAppTestHelper {

    private static ConfigurableApplicationContext context;
    private static int port = -1;

    /**
     * Where the dev bundle goes, relative to client/: not Angular's default dist/client, which holds
     * the production build that deploy.sh packs into the WAR and the native image. Built there, it
     * replaced that build, and the native image served a client that looks for the app at / instead
     * of /qwixx/.
     */
    private static final String E2E_BUNDLE = "dist/e2e";

    public static synchronized void startApp() {
        if (context != null) return;

        Path clientRoot = Path.of(System.getProperty("user.dir")).resolve("../client").normalize().toAbsolutePath();
        buildAngularDevBundle(clientRoot.toFile());

        String clientDist = clientRoot.resolve(E2E_BUNDLE + "/browser").toString();
        SpringApplication app = new SpringApplication(QwixxApplication.class);
        // "e2e" profile: enables TestController, disables demo-game auto-setup
        app.setAdditionalProfiles("e2e");
        // port=0 lets the OS pick a free port, avoiding conflicts with any running servers
        context = app.run(
                "--server.port=0",
                "--spring.web.resources.static-locations=file:" + clientDist + "/"
        );
        port = ((WebServerApplicationContext) context).getWebServer().getPort();
    }

    public static synchronized int getPort() {
        if (port < 0) throw new IllegalStateException("App not started yet");
        return port;
    }

    public static synchronized void stopApp() {
        if (context != null) {
            context.close();
            context = null;
        }
    }

    /**
     * Builds the Angular app with the development configuration (apiBaseUrl='').
     * This ensures API calls go to /gamestates/... instead of /qwixx/gamestates/...
     * so no path-prefix filter is needed on the Spring side.
     */
    private static void buildAngularDevBundle(File clientDir) {
        try {
            System.out.println("[E2E] Building Angular dev bundle…");
            String[] cmd = isWindows()
                    ? new String[]{"cmd", "/c", "npm", "run", "build", "--", "--configuration=development", "--output-path=" + E2E_BUNDLE}
                    : new String[]{"npm", "run", "build", "--", "--configuration=development", "--output-path=" + E2E_BUNDLE};

            // Never inheritIO(): this JVM's native stdin/stdout is Failsafe's command channel, and a
            // child process touching it fails the build with "std/in stream corrupted".
            Process build = new ProcessBuilder(cmd)
                    .directory(clientDir)
                    .redirectErrorStream(true)
                    .start();
            build.getOutputStream().close();
            build.getInputStream().transferTo(System.out);
            int exit = build.waitFor();

            if (exit != 0) throw new IllegalStateException("Angular dev build failed (exit " + exit + ")");
            System.out.println("[E2E] Angular dev bundle ready.");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Angular build interrupted", e);
        } catch (Exception e) {
            throw new IllegalStateException("Angular build failed: " + e.getMessage(), e);
        }
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase().contains("win");
    }
}
