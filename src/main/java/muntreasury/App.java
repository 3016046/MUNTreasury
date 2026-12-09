package muntreasury;

import muntreasury.data.DataException;
import muntreasury.data.DatabaseManager;
import muntreasury.logic.Ledger;
import muntreasury.web.Auth;
import muntreasury.web.WebServer;

import java.nio.file.Path;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;

/**
 * Starts the MUN Treasury website.
 *
 * Settings come from environment variables:
 *   DATABASE_URL     the PostgreSQL database to use. If it is not set, a local SQLite file is used instead.
 *   EDITOR_PASSWORD  password that can view and change the books
 *   VIEWER_PASSWORD  password that can only view
 *   SESSION_SECRET   random text used to sign logins (keeps people logged in when the server restarts)
 *   PORT             web port (default 7070)
 */
public class App {
    public static void main(String[] args) {
        String databaseUrl = env("DATABASE_URL");
        boolean local = databaseUrl == null;
        int port = env("PORT") == null ? 7070 : Integer.parseInt(env("PORT"));

        String editorPassword = env("EDITOR_PASSWORD");
        String viewerPassword = env("VIEWER_PASSWORD");
        if (editorPassword == null || viewerPassword == null) {
            if (!local) {
                fail("Set both EDITOR_PASSWORD and VIEWER_PASSWORD before running with an online database.");
            }
            editorPassword = editorPassword == null ? "editor" : editorPassword;
            viewerPassword = viewerPassword == null ? "viewer" : viewerPassword;
            System.out.println("Local test mode: the passwords are \"" + editorPassword + "\" (editor) and \""
                    + viewerPassword + "\" (viewer).");
        }
        String secret = env("SESSION_SECRET");
        if (secret == null) {
            byte[] random = new byte[32];
            new SecureRandom().nextBytes(random);
            secret = Base64.getEncoder().encodeToString(random);
            if (!local) {
                System.out.println("Warning: SESSION_SECRET is not set, so everyone will be logged out "
                        + "whenever the server restarts.");
            }
        }

        try {
            DatabaseManager db = local
                    ? DatabaseManager.sqlite(Path.of(env("SQLITE_FILE") == null ? "data/munt-treasury.db" : env("SQLITE_FILE")))
                    : DatabaseManager.postgres(databaseUrl);
            Ledger ledger = new Ledger(db);
            Auth auth = new Auth(editorPassword, viewerPassword, secret, Clock.systemUTC());
            new WebServer(ledger, auth).create().start(port);
            Runtime.getRuntime().addShutdownHook(new Thread(db::close));
            System.out.println("MUN Treasury is running with " + db.getDescription()
                    + (local ? ". Open http://localhost:" + port + " in your browser." : "."));
        } catch (DataException e) {
            fail(e.getMessage() + (e.getCause() != null ? ": " + e.getCause().getMessage() : ""));
        } catch (IllegalArgumentException e) {
            fail(e.getMessage());
        }
    }

    private static String env(String name) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static void fail(String message) {
        System.err.println("MUN Treasury could not start: " + message);
        System.exit(1);
    }
}
