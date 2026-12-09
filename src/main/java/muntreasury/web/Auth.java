package muntreasury.web;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Checks the two shared passwords and issues signed login tokens.
 *
 * A token says "this browser is logged in as EDITOR (or VIEWER) named X until time T", and is signed with
 * an HMAC so it can't be forged or changed. The signing key includes the role's password, so changing a
 * password logs out everyone who used the old one. Tokens survive server restarts because nothing is
 * stored on the server.
 */
public class Auth {
    public static final Duration SESSION_LENGTH = Duration.ofDays(30);
    private static final int MAX_FAILURES = 10;
    private static final Duration LOCKOUT = Duration.ofMinutes(10);
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    private final byte[] editorPassword;
    private final byte[] viewerPassword;
    private final byte[] secret;
    private final Clock clock;
    private final Map<String, Failures> failuresByIp = new ConcurrentHashMap<>();

    public Auth(String editorPassword, String viewerPassword, String secret, Clock clock) {
        if (editorPassword == null || editorPassword.isEmpty() || viewerPassword == null || viewerPassword.isEmpty()) {
            throw new IllegalArgumentException("Both the editor and viewer passwords must be set.");
        }
        if (editorPassword.equals(viewerPassword)) {
            throw new IllegalArgumentException("The editor and viewer passwords must be different.");
        }
        this.editorPassword = editorPassword.getBytes(StandardCharsets.UTF_8);
        this.viewerPassword = viewerPassword.getBytes(StandardCharsets.UTF_8);
        this.secret = secret.getBytes(StandardCharsets.UTF_8);
        this.clock = clock;
    }

    /** Thrown when someone from one address has guessed wrong too many times. */
    public static class TooManyAttemptsException extends Exception {
        public TooManyAttemptsException() {
            super("Too many wrong passwords. Wait 10 minutes and try again.");
        }
    }

    private static final class Failures {
        int count;
        long since;
    }

    /**
     * Checks a password and returns the role it unlocks, or null if it is wrong.
     *
     * @param ip the visitor's address, used to slow down password guessing
     */
    public Role checkPassword(String password, String ip) throws TooManyAttemptsException {
        long now = clock.millis();
        Failures f = failuresByIp.get(ip);
        if (f != null && f.count >= MAX_FAILURES && now - f.since < LOCKOUT.toMillis()) {
            throw new TooManyAttemptsException();
        }
        byte[] given = password == null ? new byte[0] : password.getBytes(StandardCharsets.UTF_8);
        // Compare both, in constant time, so the response time doesn't leak anything
        boolean editor = MessageDigest.isEqual(sha256(given), sha256(editorPassword));
        boolean viewer = MessageDigest.isEqual(sha256(given), sha256(viewerPassword));
        if (editor || viewer) {
            failuresByIp.remove(ip);
            return editor ? Role.EDITOR : Role.VIEWER;
        }
        failuresByIp.compute(ip, (k, old) -> {
            Failures n = old == null || now - old.since >= LOCKOUT.toMillis() ? new Failures() : old;
            if (n.count == 0) {
                n.since = now;
            }
            n.count++;
            return n;
        });
        return null;
    }

    /** Makes a signed token for a logged-in session. */
    public String issueToken(Session session) {
        long expires = clock.instant().plus(SESSION_LENGTH).getEpochSecond();
        String payload = session.role().name() + "|" + expires + "|"
                + B64.encodeToString(session.name().getBytes(StandardCharsets.UTF_8));
        String encoded = B64.encodeToString(payload.getBytes(StandardCharsets.UTF_8));
        return encoded + "." + B64.encodeToString(sign(encoded, session.role()));
    }

    /** Reads a token back. Returns null if it is missing, forged, from an old password, or expired. */
    public Session readToken(String token) {
        if (token == null) {
            return null;
        }
        int dot = token.indexOf('.');
        if (dot < 0) {
            return null;
        }
        try {
            String encoded = token.substring(0, dot);
            String[] parts = new String(B64D.decode(encoded), StandardCharsets.UTF_8).split("\\|", -1);
            if (parts.length != 3) {
                return null;
            }
            Role role = Role.valueOf(parts[0]);
            byte[] signature = B64D.decode(token.substring(dot + 1));
            if (!MessageDigest.isEqual(signature, sign(encoded, role))) {
                return null;
            }
            if (Long.parseLong(parts[1]) < clock.instant().getEpochSecond()) {
                return null;
            }
            return new Session(role, new String(B64D.decode(parts[2]), StandardCharsets.UTF_8));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private byte[] sign(String data, Role role) {
        try {
            byte[] password = role == Role.EDITOR ? editorPassword : viewerPassword;
            byte[] key = sha256(concat(secret, new byte[]{0}, password));
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] sha256(byte[] data) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(data);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private static byte[] concat(byte[]... arrays) {
        int length = 0;
        for (byte[] a : arrays) {
            length += a.length;
        }
        byte[] result = new byte[length];
        int pos = 0;
        for (byte[] a : arrays) {
            System.arraycopy(a, 0, result, pos, a.length);
            pos += a.length;
        }
        return result;
    }
}
