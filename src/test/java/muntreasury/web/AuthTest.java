package muntreasury.web;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AuthTest {
    private static final Clock NOW = Clock.fixed(Instant.parse("2026-12-01T12:00:00Z"), ZoneOffset.UTC);
    private final Auth auth = new Auth("edit-pw", "view-pw", "secret", NOW);

    @Test
    void passwordsUnlockTheRightRole() throws Exception {
        assertEquals(Role.EDITOR, auth.checkPassword("edit-pw", "1.1.1.1"));
        assertEquals(Role.VIEWER, auth.checkPassword("view-pw", "1.1.1.1"));
        assertNull(auth.checkPassword("wrong", "1.1.1.1"));
        assertNull(auth.checkPassword(null, "1.1.1.1"));
    }

    @Test
    void passwordsMustBeSetAndDifferent() {
        assertThrows(IllegalArgumentException.class, () -> new Auth("same", "same", "s", NOW));
        assertThrows(IllegalArgumentException.class, () -> new Auth("", "x", "s", NOW));
    }

    @Test
    void tokenRoundTrip() {
        Session s = new Session(Role.EDITOR, "Maya | VP");
        assertEquals(s, auth.readToken(auth.issueToken(s)));
    }

    @Test
    void tamperedOrForeignTokensAreRejected() {
        String viewer = auth.issueToken(new Session(Role.VIEWER, "Sam"));
        String editor = auth.issueToken(new Session(Role.EDITOR, "Sam"));
        // Swap the signed part: claims EDITOR with the viewer's signature
        String forged = editor.substring(0, editor.indexOf('.')) + viewer.substring(viewer.indexOf('.'));
        assertNull(auth.readToken(forged));
        assertNull(auth.readToken("garbage"));
        assertNull(auth.readToken(""));
        assertNull(auth.readToken(null));
        Auth otherSecret = new Auth("edit-pw", "view-pw", "different", NOW);
        assertNull(otherSecret.readToken(editor));
    }

    @Test
    void changingThePasswordLogsEveryoneOut() {
        String token = auth.issueToken(new Session(Role.EDITOR, "Sam"));
        Auth changed = new Auth("new-edit-pw", "view-pw", "secret", NOW);
        assertNull(changed.readToken(token));
    }

    @Test
    void tokensExpire() {
        String token = auth.issueToken(new Session(Role.VIEWER, "Sam"));
        Clock later = Clock.offset(NOW, Auth.SESSION_LENGTH.plus(Duration.ofMinutes(1)));
        assertNull(new Auth("edit-pw", "view-pw", "secret", later).readToken(token));
    }

    @Test
    void tooManyWrongGuessesLockOut() throws Exception {
        for (int i = 0; i < 10; i++) {
            assertNull(auth.checkPassword("guess" + i, "9.9.9.9"));
        }
        assertThrows(Auth.TooManyAttemptsException.class, () -> auth.checkPassword("edit-pw", "9.9.9.9"));
        // Someone else is not affected
        assertEquals(Role.EDITOR, auth.checkPassword("edit-pw", "8.8.8.8"));
    }
}
