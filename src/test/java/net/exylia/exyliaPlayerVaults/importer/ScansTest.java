package net.exylia.exyliaPlayerVaults.importer;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ScansTest {

    private static final UUID A = UUID.fromString("8f0e1c4a-3b7d-4e55-9a10-0d2b6c8e7f01");
    private static final UUID B = UUID.fromString("11111111-2222-3333-4444-555555555555");

    @Test
    void playerVaultsXFilesBecomeVaultsAndEveryOddEntryBecomesAProblem() throws Exception {
        Scan scan = PlayerVaultsXScan.scan(ImporterFixtures.dir("playervaultsx/newvaults"));

        StoredVault first = scan.vaults().stream().filter(v -> v.owner().equals(A) && v.number() == 1).findFirst().orElseThrow();
        assertEquals(27, first.slots().size());
        assertEquals(2, first.used());
        assertEquals(0, scan.vaults().stream().filter(v -> v.owner().equals(A) && v.number() == 2).findFirst().orElseThrow().used());
        assertEquals(54, scan.vaults().stream().filter(v -> v.owner().equals(A) && v.number() == 2).findFirst().orElseThrow().slots().size());
        assertEquals(45, scan.vaults().stream().filter(v -> v.owner().equals(A) && v.number() == 5).findFirst().orElseThrow().slots().size());
        assertEquals(1, scan.vaults().stream().filter(v -> v.owner().equals(B)).count());
        // vault3 truncated, 'notes' is not a vault, not-a-player.yml is not a UUID.
        assertEquals(3, scan.problems().size());
        assertTrue(scan.problems().stream().anyMatch(p -> p.number() == 3 && p.owner().equals(A.toString())));
        assertTrue(scan.problems().stream().anyMatch(p -> p.file().equals("not-a-player.yml")));
        assertTrue(scan.problems().stream().anyMatch(p -> p.detail().contains("notes")));
    }

    @Test
    void vaultNumbersComeFromTheKey() {
        assertEquals(12, PlayerVaultsXScan.vaultNumber("vault12"));
        assertEquals(0, PlayerVaultsXScan.vaultNumber("vault"));
        assertEquals(0, PlayerVaultsXScan.vaultNumber("vaultx"));
        assertEquals(0, PlayerVaultsXScan.vaultNumber("other1"));
    }

    private static Map<String, Object> row(Object uuid, Object id, Object storage, Object icon) {
        Map<String, Object> row = new HashMap<>();
        row.put("uuid", uuid);
        row.put("id", id);
        row.put("storage", storage);
        row.put("icon", icon);
        return row;
    }

    @Test
    void axVaultsRowsKeepNumbersIconsAndExactItems() throws Exception {
        byte[] two = ImporterFixtures.bytes("axvaults/storage-two-items.bin");
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row(A.toString(), 3, two, "diamond"));
        rows.add(row(B.toString(), 1L, ImporterFixtures.bytes("axvaults/storage-empty.bin"), null));
        rows.add(row(B.toString(), 2, null, ""));
        Scan scan = AxVaultsScan.scan(rows);

        assertTrue(scan.problems().isEmpty());
        assertEquals(3, scan.vaults().size());
        StoredVault vault = scan.vaults().get(0);
        assertEquals(3, vault.number());
        assertEquals("DIAMOND", vault.icon());
        assertEquals(2, vault.used());
        assertEquals(0, scan.vaults().get(1).used());
        assertEquals(0, scan.vaults().get(2).used());
    }

    @Test
    void axVaultsRowsThatCannotBeTrustedAreListedNotGuessed() throws Exception {
        byte[] two = ImporterFixtures.bytes("axvaults/storage-two-items.bin");
        List<Map<String, Object>> rows = new ArrayList<>();
        rows.add(row("garbage", 1, two, null));
        rows.add(row(A.toString(), 0, two, null));
        rows.add(row(A.toString(), 4, ImporterFixtures.bytes("axvaults/storage-negative.bin"), null));
        rows.add(row(B.toString(), 5, two, null));
        rows.add(row(B.toString(), 5, two, null));
        rows.add(row(B.toString(), 6, "not bytes", null));
        Scan scan = AxVaultsScan.scan(rows);

        assertTrue(scan.vaults().isEmpty());
        assertEquals(6, scan.problems().size());
    }
}
