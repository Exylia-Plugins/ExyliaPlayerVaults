package net.exylia.exyliaPlayerVaults.importer;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.file.Files;
import java.util.Base64;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VaultFormatsTest {

    private static String pvx(byte[]... items) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeInt(items.length);
        for (byte[] item : items) {
            byte[] stored = item == null ? new byte[]{0} : item;
            out.writeInt(stored.length);
            out.write(stored);
        }
        return Base64.getMimeEncoder().encodeToString(bytes.toByteArray());
    }

    @Test
    void playerVaultsXKeepsEverySlotAndItsExactBytes() throws Exception {
        byte[] diamond = ImporterFixtures.bytes("item-diamond.bin");
        List<byte[]> slots = VaultFormats.playerVaultsX(pvx(diamond, null, null));
        assertEquals(3, slots.size());
        assertArrayEquals(diamond, slots.get(0));
        assertNull(slots.get(1));
        assertNull(slots.get(2));
    }

    @Test
    void playerVaultsXRefusesATruncatedVaultWhole() throws Exception {
        byte[] diamond = ImporterFixtures.bytes("item-diamond.bin");
        String whole = pvx(diamond, diamond);
        byte[] raw = Base64.getMimeDecoder().decode(whole);
        String cut = Base64.getMimeEncoder().encodeToString(java.util.Arrays.copyOf(raw, raw.length - 10));
        assertThrows(BadVault.class, () -> VaultFormats.playerVaultsX(cut));
        assertThrows(BadVault.class, () -> VaultFormats.playerVaultsX("***not base64***"));
    }

    @Test
    void playerVaultsXNamesTheOldJavaStreamFormat() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (org.bukkit.util.io.BukkitObjectOutputStream out = new org.bukkit.util.io.BukkitObjectOutputStream(bytes)) {
            out.writeInt(0);
        }
        BadVault bad = assertThrows(BadVault.class,
                () -> VaultFormats.playerVaultsX(Base64.getMimeEncoder().encodeToString(bytes.toByteArray())));
        assertTrue(bad.getMessage().contains("pre-4.0"));
    }

    @Test
    void axVaultsReadsShortLengthsAndEmptySlots() throws Exception {
        List<byte[]> slots = VaultFormats.axVaults(ImporterFixtures.bytes("axvaults/storage-two-items.bin"));
        assertEquals(54, slots.size());
        assertArrayEquals(ImporterFixtures.bytes("item-diamond.bin"), slots.get(0));
        assertArrayEquals(ImporterFixtures.bytes("item-sword.bin"), slots.get(53));
        assertEquals(2, slots.stream().filter(java.util.Objects::nonNull).count());
        assertEquals(0, VaultFormats.axVaults(ImporterFixtures.bytes("axvaults/storage-empty.bin")).stream()
                .filter(java.util.Objects::nonNull).count());
    }

    @Test
    void axVaultsRefusesWhatItSavedDamaged() throws Exception {
        assertThrows(BadVault.class, () -> VaultFormats.axVaults(ImporterFixtures.bytes("axvaults/storage-negative.bin")));
        byte[] whole = ImporterFixtures.bytes("axvaults/storage-two-items.bin");
        assertThrows(BadVault.class, () -> VaultFormats.axVaults(java.util.Arrays.copyOf(whole, whole.length - 3)));
        assertThrows(BadVault.class, () -> VaultFormats.axVaults(null));
    }

    @Test
    void anItemWithoutADataVersionIsNotGuessedAt() throws Exception {
        assertTrue(VaultFormats.hasDataVersion(ImporterFixtures.bytes("item-diamond.bin")));
        assertFalse(VaultFormats.hasDataVersion(ImporterFixtures.bytes("item-old.bin")));
        assertFalse(VaultFormats.hasDataVersion(new byte[]{1, 2, 3}));
        BadVault bad = assertThrows(BadVault.class, () -> VaultFormats.stacks(List.of(ImporterFixtures.bytes("item-old.bin"))));
        assertTrue(bad.getMessage().contains("slot 1"));
        assertTrue(Files.size(ImporterFixtures.dir("item-old.bin")) > 0);
    }
}
