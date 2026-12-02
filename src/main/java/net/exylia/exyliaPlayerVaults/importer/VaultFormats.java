package net.exylia.exyliaPlayerVaults.importer;

import org.bukkit.inventory.ItemStack;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.zip.GZIPInputStream;

/**
 * The byte layouts the two sources keep a vault in, read exactly as they write
 * them.
 *
 * <p>PlayerVaultsX 4.4.15 ({@code CardboardBoxSerialization}, CardboardBox 3.1.0): a
 * MIME base64 string of {@code int slots}, then per slot {@code int length} and
 * the item, which is {@code ItemStack#serializeAsBytes} (gzip NBT with a
 * {@code DataVersion}); an empty slot is the single byte {@code 0}.
 *
 * <p>AxVaults 2.16.1 (AxAPI {@code ItemArraySerializer}): {@code int slots}, then per
 * slot a signed {@code short length} and the same item bytes; an empty slot is length 0.
 */
public final class VaultFormats {

    private VaultFormats() {
        throw new AssertionError("No instances.");
    }

    /** A PlayerVaultsX {@code vault<N>} value. */
    public static List<byte[]> playerVaultsX(String stored) throws BadVault {
        byte[] bytes;
        try {
            bytes = Base64.getMimeDecoder().decode(stored);
        } catch (IllegalArgumentException failure) {
            throw new BadVault("the stored text is not base64", failure);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xAC && (bytes[1] & 0xFF) == 0xED) {
            throw new BadVault("it uses PlayerVaults' pre-4.0 format, which PlayerVaultsX converts when it starts");
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
            int slots = in.readInt();
            if (slots < 0 || slots > 1024) throw new BadVault("it claims " + slots + " slots");
            List<byte[]> items = new ArrayList<>(slots);
            for (int slot = 0; slot < slots; slot++) {
                int length = in.readInt();
                if (length < 0 || length > in.available()) throw new BadVault("slot " + (slot + 1) + " is cut short");
                byte[] item = new byte[length];
                in.readFully(item);
                items.add(emptyOrItem(item));
            }
            if (in.available() > 0) throw new BadVault("it has " + in.available() + " bytes after its last slot");
            return items;
        } catch (IOException failure) {
            throw new BadVault("it ends before its last slot", failure);
        }
    }

    /** An AxVaults {@code storage} blob. */
    public static List<byte[]> axVaults(byte[] blob) throws BadVault {
        if (blob == null) throw new BadVault("it has no stored contents");
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(blob))) {
            int slots = in.readInt();
            if (slots < 0 || slots > 1024) throw new BadVault("it claims " + slots + " slots");
            List<byte[]> items = new ArrayList<>(slots);
            for (int slot = 0; slot < slots; slot++) {
                short length = in.readShort();
                // AxVaults writes the length as a signed short: an item over 32767 bytes was already corrupted when it saved.
                if (length < 0) throw new BadVault("slot " + (slot + 1) + " has a negative length, AxVaults saved it damaged");
                if (length > in.available()) throw new BadVault("slot " + (slot + 1) + " is cut short");
                byte[] item = new byte[length];
                in.readFully(item);
                items.add(emptyOrItem(item));
            }
            if (in.available() > 0) throw new BadVault("it has " + in.available() + " bytes after its last slot");
            return items;
        } catch (IOException failure) {
            throw new BadVault("it ends before its last slot", failure);
        }
    }

    private static byte[] emptyOrItem(byte[] item) {
        return item.length == 0 || (item.length == 1 && item[0] == 0) ? null : item;
    }

    /**
     * Turns stored items into stacks, all or nothing.
     *
     * @throws BadVault naming the first slot that cannot be read exactly
     */
    public static ItemStack[] stacks(List<byte[]> slots) throws BadVault {
        ItemStack[] stacks = new ItemStack[slots.size()];
        for (int slot = 0; slot < stacks.length; slot++) {
            byte[] item = slots.get(slot);
            if (item == null) continue;
            if (!hasDataVersion(item)) {
                throw new BadVault("slot " + (slot + 1) + " was saved by a server older than 1.13, which cannot be converted exactly");
            }
            try {
                ItemStack stack = ItemStack.deserializeBytes(item);
                stacks[slot] = stack.getType().isAir() ? null : stack;
            } catch (RuntimeException failure) {
                throw new BadVault("slot " + (slot + 1) + " cannot be read (" + failure.getMessage() + ")", failure);
            }
        }
        return stacks;
    }

    /** Whether gzip NBT carries a {@code DataVersion} int, which the server's data fixers need to read it. */
    static boolean hasDataVersion(byte[] item) {
        try (GZIPInputStream in = new GZIPInputStream(new ByteArrayInputStream(item))) {
            byte[] nbt = in.readAllBytes();
            byte[] name = "DataVersion".getBytes(StandardCharsets.UTF_8);
            // TAG_Int (3), name length (short), name.
            byte[] header = new byte[3 + name.length];
            header[0] = 3;
            header[2] = (byte) name.length;
            System.arraycopy(name, 0, header, 3, name.length);
            for (int at = 0; at <= nbt.length - header.length; at++) {
                if (nbt[at] == 3 && Arrays.equals(nbt, at, at + header.length, header, 0, header.length)) return true;
            }
            return false;
        } catch (IOException notGzip) {
            return false;
        }
    }
}
