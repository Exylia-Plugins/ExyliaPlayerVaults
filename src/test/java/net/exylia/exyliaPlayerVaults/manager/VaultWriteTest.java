package net.exylia.exyliaPlayerVaults.manager;

import net.exylia.exyliaPlayerVaults.ExyliaPlayerVaults;
import net.exylia.exyliaPlayerVaults.database.VaultEntity;
import net.exylia.exyliaPlayerVaults.testing.TestServer;
import net.exylia.lib.database.Databases;
import net.exylia.lib.database.MemoryDatabase;
import net.exylia.lib.database.Repository;
import net.exylia.lib.task.TaskScheduler;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A vault window's writes land only over the row it read.
 *
 * <p>The contents are left empty: stacks need a running server to be stored,
 * and what is compared is the version, not the contents.
 */
class VaultWriteTest {

    private static Plugin plugin;
    private static Repository<VaultEntity> repo;
    private static VaultsManager manager;

    @BeforeAll
    static void server() throws Exception {
        TestServer.install();
        plugin = TestServer.plugin("VaultsServer");
        MemoryDatabase.install(plugin, "vault-writes");
        repo = Databases.of(plugin).repository(VaultEntity.class);
        manager = TestServer.allocate(VaultsManager.class);
        TestServer.set(manager, "repo", repo);
    }

    /** A window on a vault, as it was when its row was read. */
    private static VaultHolder window(UUID owner, boolean exists, Long version) {
        return new VaultHolder(owner, "Owner", 1, UUID.randomUUID(), false, new CompletableFuture<>(),
                new ItemStack[0], new ItemStack[0], 0, 0, true, exists, version);
    }

    private static VaultEntity row(UUID owner, long version) {
        return new VaultEntity(owner, 1, null, version);
    }

    private static Long stored(UUID owner) throws Exception {
        return repo.find(VaultEntity.id(owner, 1)).get(30, TimeUnit.SECONDS).map(VaultEntity::version).orElse(null);
    }

    @Test
    @DisplayName("a write over a row another server wrote since is refused, and the newer row kept")
    void newerRowKept() throws Exception {
        UUID owner = UUID.randomUUID();
        repo.save(row(owner, 100L)).get(30, TimeUnit.SECONDS);
        VaultHolder window = window(owner, true, 100L);
        repo.save(row(owner, 200L)).get(30, TimeUnit.SECONDS);

        VaultsManager.Outcome outcome = manager.save(window, row(owner, 300L), 1).get(30, TimeUnit.SECONDS);

        assertEquals(VaultsManager.Outcome.CONFLICT, outcome);
        assertEquals(200L, stored(owner), "the other server's vault was overwritten");
    }

    @Test
    @DisplayName("a vault's first write does not overwrite a row another server created meanwhile")
    void createdMeanwhileKept() throws Exception {
        UUID owner = UUID.randomUUID();
        VaultHolder window = window(owner, false, null);
        repo.save(row(owner, 200L)).get(30, TimeUnit.SECONDS);

        VaultsManager.Outcome outcome = manager.save(window, row(owner, 300L), 1).get(30, TimeUnit.SECONDS);

        assertEquals(VaultsManager.Outcome.CONFLICT, outcome);
        assertEquals(200L, stored(owner), "the other server's vault was overwritten");
    }

    @Test
    @DisplayName("a new vault's first write creates its row")
    void firstWrite() throws Exception {
        UUID owner = UUID.randomUUID();

        VaultsManager.Outcome outcome = manager.save(window(owner, false, null), row(owner, 300L), 1)
                .get(30, TimeUnit.SECONDS);

        assertEquals(VaultsManager.Outcome.WRITTEN, outcome);
        assertEquals(300L, stored(owner));
    }

    @Test
    @DisplayName("a write finding an earlier unanswered write of its own carries on from it")
    void unansweredWriteAdopted() throws Exception {
        UUID owner = UUID.randomUUID();
        repo.save(row(owner, 100L)).get(30, TimeUnit.SECONDS);
        VaultHolder window = window(owner, true, 100L);
        window.unconfirmed(500L, new ItemStack[0]);
        repo.save(row(owner, 500L)).get(30, TimeUnit.SECONDS);

        VaultsManager.Outcome outcome = manager.save(window, row(owner, 600L), 1).get(30, TimeUnit.SECONDS);

        assertEquals(VaultsManager.Outcome.WRITTEN, outcome);
        assertEquals(600L, stored(owner));
    }

    @Test
    @DisplayName("a write waiting to be tried again is tried at once when the server stops")
    void shutdownCutsTheWaitShort() throws Exception {
        ExyliaPlayerVaults core = TestServer.allocate(ExyliaPlayerVaults.class);
        // The server's scheduler, which runs nothing while plugins are being disabled.
        TestServer.set(core, "tasks", Proxy.newProxyInstance(TaskScheduler.class.getClassLoader(),
                new Class<?>[]{TaskScheduler.class}, (proxy, method, args) -> null));
        VaultsManager stopping = TestServer.allocate(VaultsManager.class);
        TestServer.set(stopping, "core", core);
        for (String map : List.of("windows", "viewing", "opening", "waiting")) {
            TestServer.set(stopping, map, new ConcurrentHashMap<>());
        }
        TestServer.set(stopping, "holds", ConcurrentHashMap.newKeySet());
        AtomicInteger tried = new AtomicInteger();

        stopping.later(100L, tried::incrementAndGet);
        assertEquals(0, tried.get());
        stopping.shutdown();

        assertEquals(1, tried.get(), "the vault's last write was left waiting");
    }

    @Test
    @DisplayName("a row whose stored count is above the stacks read back is not readable")
    void unreadableStacksNoticed() {
        String owner = UUID.randomUUID().toString();
        assertFalse(new VaultEntity("a", owner, 1, new ItemStack[54], 3, 0L, 1L).readable());
        assertFalse(new VaultEntity("a", owner, 1, null, 3, 0L, 1L).readable());
        assertTrue(new VaultEntity("a", owner, 1, null, 0, 0L, 1L).readable());
        assertTrue(new VaultEntity("a", owner, 1, null, null, 0L, null).readable());
    }
}
