package io.blocktics.notifications;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationsAppTest {

    @Test
    void descriptorAndPermissionsAreConfigured() {
        NotificationsApp app = new NotificationsApp();
        assertEquals("notifications", app.descriptor().name());
        assertFalse(app.descriptor().bundled());
        assertEquals(3, app.permissions().size());
        assertTrue(app.routes().stream().anyMatch(r -> r.prefix().equals("/api/v1/notifications")));
        assertEquals(1, app.widgets().size());
    }
}
