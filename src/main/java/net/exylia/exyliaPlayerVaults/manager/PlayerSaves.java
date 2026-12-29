package net.exylia.exyliaPlayerVaults.manager;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * When a viewer's player file is saved after a vault write.
 *
 * <p>Saving the file is a synchronous disk write on the player's thread, and
 * a viewer moving items writes the vault several times a second: one save per
 * write held the tick on disk I/O. So a save waits for the one already
 * scheduled, and saves come at most once per {@link #WINDOW_MILLIS}, the last
 * of a burst trailing after its last write. A window's last write, as it
 * closes, is saved at once, since nothing after it would carry it.
 */
final class PlayerSaves {

    /** The longest an item can be in a vault and still in a saved inventory, mid-session. */
    static final long WINDOW_MILLIS = 2_000L;

    /** Asked for in the same breath as a save already waiting; it carries this one. */
    static final long CARRIED = -1L;

    private final Set<UUID> pending = new HashSet<>();
    private final Map<UUID, Long> lastSaved = new HashMap<>();

    /**
     * How long from now to save this viewer, in milliseconds; {@link #CARRIED}
     * when a save already waiting will do.
     */
    synchronized long request(UUID viewer, long now, boolean closing) {
        if (closing) {
            pending.add(viewer);
            return 0L;
        }
        if (!pending.add(viewer)) return CARRIED;
        Long last = lastSaved.get(viewer);
        return last == null ? 0L : Math.max(0L, last + WINDOW_MILLIS - now);
    }

    /** The save ran: the next one is a window away. */
    synchronized void saved(UUID viewer, long now) {
        pending.remove(viewer);
        lastSaved.put(viewer, now);
    }

    /** The viewer left before the save ran; the server saves them as they quit. */
    synchronized void dropped(UUID viewer) {
        pending.remove(viewer);
        lastSaved.remove(viewer);
    }
}
