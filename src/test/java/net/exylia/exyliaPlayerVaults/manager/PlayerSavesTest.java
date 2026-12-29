package net.exylia.exyliaPlayerVaults.manager;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** A viewer's player file is saved once a window while they write, and at once as the window closes. */
class PlayerSavesTest {

    private static final long WINDOW = PlayerSaves.WINDOW_MILLIS;

    @Test
    @DisplayName("the first write saves at once, and writes while that save waits ride on it")
    void firstWriteSavesAtOnce() {
        PlayerSaves saves = new PlayerSaves();
        UUID viewer = UUID.randomUUID();
        assertEquals(0L, saves.request(viewer, 1_000L, false));
        assertEquals(PlayerSaves.CARRIED, saves.request(viewer, 1_010L, false));
        assertEquals(0L, saves.request(UUID.randomUUID(), 1_010L, false), "another viewer waited on this one");
    }

    @Test
    @DisplayName("a burst after a save trails one window behind it, as one save")
    void burstTrails() {
        PlayerSaves saves = new PlayerSaves();
        UUID viewer = UUID.randomUUID();
        saves.request(viewer, 1_000L, false);
        saves.saved(viewer, 1_000L);
        assertEquals(WINDOW - 500L, saves.request(viewer, 1_500L, false));
        assertEquals(PlayerSaves.CARRIED, saves.request(viewer, 1_700L, false));
        saves.saved(viewer, 1_000L + WINDOW);
        assertEquals(0L, saves.request(viewer, 1_000L + 3 * WINDOW, false));
    }

    @Test
    @DisplayName("the write a window closes with is saved at once, whatever is waiting")
    void closingSavesAtOnce() {
        PlayerSaves saves = new PlayerSaves();
        UUID viewer = UUID.randomUUID();
        saves.request(viewer, 1_000L, false);
        saves.saved(viewer, 1_000L);
        saves.request(viewer, 1_100L, false);
        assertEquals(0L, saves.request(viewer, 1_200L, true));
    }

    @Test
    @DisplayName("a viewer who left starts over")
    void droppedStartsOver() {
        PlayerSaves saves = new PlayerSaves();
        UUID viewer = UUID.randomUUID();
        saves.request(viewer, 1_000L, false);
        saves.saved(viewer, 1_000L);
        saves.request(viewer, 1_100L, false);
        saves.dropped(viewer);
        assertEquals(0L, saves.request(viewer, 1_200L, false));
    }
}
