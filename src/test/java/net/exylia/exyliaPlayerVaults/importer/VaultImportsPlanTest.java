package net.exylia.exyliaPlayerVaults.importer;

import net.exylia.exyliaPlayerVaults.config.VaultMessages;
import net.exylia.lib.imports.ImportPlan;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VaultImportsPlanTest {

    private static final UUID A = UUID.fromString("8f0e1c4a-3b7d-4e55-9a10-0d2b6c8e7f01");
    private static final UUID B = UUID.fromString("11111111-2222-3333-4444-555555555555");
    private static final VaultMessages TEXTS = new VaultMessages();

    private static StoredVault vault(UUID owner, int number, int size, int... filled) {
        List<byte[]> slots = new ArrayList<>();
        for (int i = 0; i < size; i++) slots.add(null);
        for (int slot : filled) slots.set(slot, new byte[]{(byte) slot});
        return new StoredVault(owner, number, slots, null, "test");
    }

    private static long found(ImportPlan plan, String label) {
        return plan.found().stream().filter(c -> c.label().equals(label)).mapToLong(ImportPlan.Count::count).sum();
    }

    private static ImportPlan prepare(Scan scan, VaultImports.Existing existing, VaultImports.Stacks stacks) {
        return VaultImports.prepare(scan, existing, stacks, UUID::toString, TEXTS, 54, 27, 20, ready -> run -> { })
                .build();
    }

    private static final VaultImports.Stacks ALL_OK = slots -> new ItemStack[slots.size()];

    @Test
    void importsWholeVaultsAndCountsWhatItFinds() {
        Scan scan = Scan.empty();
        scan.vaults().add(vault(A, 1, 27, 0, 13));
        scan.vaults().add(vault(A, 2, 54));
        scan.vaults().add(vault(B, 1, 9, 2));

        ImportPlan plan = prepare(scan, owner -> Map.of(), ALL_OK);

        assertEquals(2, found(plan, TEXTS.importLabelVaults()));
        assertEquals(2, found(plan, TEXTS.importLabelPlayers()));
        assertEquals(3, found(plan, TEXTS.importLabelStacks()));
        assertTrue(plan.skipped().isEmpty());
        assertNotNull(plan.writer());
        assertTrue(plan.notes().stream().anyMatch(n -> n.startsWith("1 empty vault")));
    }

    @Test
    void aVaultThatHoldsItemsHereIsKeptAndSaidSo() {
        Scan scan = Scan.empty();
        scan.vaults().add(vault(A, 1, 27, 0));
        scan.vaults().add(vault(A, 2, 27, 0));

        ImportPlan plan = prepare(scan, owner -> Map.of(1, 4, 2, 0), ALL_OK);

        assertEquals(1, found(plan, TEXTS.importLabelVaults()));
        assertEquals(List.of(A + " vault 1: already holds items here, kept as it is."), plan.skipped());
    }

    @Test
    void nothingLeftToImportMeansNoWriteAndASecondRunChangesNothing() {
        Scan scan = Scan.empty();
        scan.vaults().add(vault(A, 1, 27, 0));
        ImportPlan second = prepare(scan, owner -> Map.of(1, 1), ALL_OK);
        assertNull(second.writer());
        assertTrue(second.empty());
        assertEquals(1, second.skipped().size());
    }

    @Test
    void aVaultWithAnUnreadableItemIsLeftOutWholeNeverHalf() {
        Scan scan = Scan.empty();
        scan.vaults().add(vault(A, 1, 27, 0, 5));
        scan.vaults().add(vault(A, 2, 27, 1));

        ImportPlan plan = prepare(scan, owner -> Map.of(), slots -> {
            if (slots.get(5) != null) throw new BadVault("slot 6 cannot be read (boom)");
            return new ItemStack[slots.size()];
        });

        assertEquals(1, found(plan, TEXTS.importLabelVaults()));
        assertEquals(List.of(A + " vault 1: slot 6 cannot be read (boom). The whole vault was left out."), plan.skipped());
    }

    @Test
    void aBiggerVaultThanWeStoreIsSkippedNotCut() {
        Scan scan = Scan.empty();
        scan.vaults().add(vault(A, 1, 63, 60));
        ImportPlan plan = prepare(scan, owner -> Map.of(), ALL_OK);
        assertEquals(0, found(plan, TEXTS.importLabelVaults()));
        assertEquals(List.of(A + " vault 1: 63 slots, more than the 54 a vault holds here."), plan.skipped());
    }

    @Test
    void scanProblemsAndUnknownExistingVaultsAreListed() {
        Scan scan = Scan.empty();
        scan.problems().add(new Scan.Problem("x.yml", 4, A.toString(), "it ends before its last slot"));
        scan.problems().add(new Scan.Problem("bad.yml", 0, null, "the file name is not a player UUID"));
        scan.vaults().add(vault(B, 1, 9, 0));

        ImportPlan plan = prepare(scan, owner -> {
            throw new IllegalStateException("database down");
        }, ALL_OK);

        assertEquals(3, plan.skipped().size());
        assertTrue(plan.skipped().contains("bad.yml: the file name is not a player UUID."));
        assertTrue(plan.skipped().get(2).contains("already here could not be read"));
        assertNull(plan.writer());
    }

    @Test
    void notesTellAboutOverflowAndNumbersBeyondTheLimit() {
        Scan scan = Scan.empty();
        scan.vaults().add(vault(A, 30, 54, 50));
        ImportPlan plan = prepare(scan, owner -> Map.of(), ALL_OK);
        assertTrue(plan.notes().stream().anyMatch(n -> n.contains("rewards queue")));
        assertTrue(plan.notes().stream().anyMatch(n -> n.startsWith("1 vault(s) are numbered above")));
    }
}
