package net.exylia.exyliaPlayerVaults.importer;

import java.util.List;
import java.util.UUID;

/**
 * One vault as another plugin stored it, before any item is turned into a stack.
 *
 * @param owner  whose vault
 * @param number the vault's number, from 1
 * @param slots  one entry per slot of the source's vault: the stored bytes of the item, or {@code null} for an empty slot
 * @param icon   the vault's icon as a material name, or {@code null}
 * @param origin where it was read from, for the lines that mention it
 */
public record StoredVault(UUID owner, int number, List<byte[]> slots, String icon, String origin) {

    /** How many slots hold an item. */
    public int used() {
        int used = 0;
        for (byte[] slot : slots) if (slot != null) used++;
        return used;
    }
}
