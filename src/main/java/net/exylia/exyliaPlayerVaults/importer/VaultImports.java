package net.exylia.exyliaPlayerVaults.importer;

import net.exylia.exyliaPlayerVaults.ExyliaPlayerVaults;
import net.exylia.exyliaPlayerVaults.Permissions;
import net.exylia.exyliaPlayerVaults.config.VaultMessages;
import net.exylia.exyliaPlayerVaults.config.VaultSettings;
import net.exylia.exyliaPlayerVaults.manager.VaultsManager;
import net.exylia.exyliaPlayerVaults.menu.PlayersMenu;
import net.exylia.lib.database.ForeignDatabase;
import net.exylia.lib.imports.ImportContext;
import net.exylia.lib.imports.ImportPlan;
import net.exylia.lib.imports.ImportRun;
import net.exylia.lib.imports.ImportSource;
import net.exylia.lib.imports.ImportWriter;
import net.exylia.lib.imports.Imports;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;

import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;

/**
 * Migration from PlayerVaultsX and AxVaults.
 *
 * <p>Whole vaults only: a vault is imported complete or not at all, and one
 * that holds items here is never touched. Writes go through
 * {@link VaultsManager#fillEmpty}, under the same lock a player's window holds,
 * so a vault open anywhere is skipped rather than overwritten.
 */
public final class VaultImports {

    public static final String PLAYERVAULTSX = "playervaultsx";
    public static final String AXVAULTS = "axvaults";

    private VaultImports() {
        throw new AssertionError("No instances.");
    }

    /** One vault ready to write. */
    public record Ready(UUID owner, int number, ItemStack[] stacks, String icon, int used) {
    }

    /** What is already here: used slots by vault number, for one player. */
    @FunctionalInterface
    public interface Existing {
        Map<Integer, Integer> used(UUID owner) throws Exception;
    }

    /** Turns stored items into stacks. */
    @FunctionalInterface
    public interface Stacks {
        ItemStack[] of(List<byte[]> slots) throws BadVault;
    }

    /** Registers both sources; again on a reload, which replaces them. */
    public static void register(ExyliaPlayerVaults core) {
        VaultMessages texts = VaultMessages.get();
        Imports.of(core.getPlugin())
                .permission(Permissions.ADMIN)
                .commandRoot("pvadmin")
                .back(PlayersMenu::open)
                .source(ImportSource.of(PLAYERVAULTSX, "PlayerVaultsX", context -> readPlayerVaultsX(core, context))
                        .folder("PlayerVaults").icon("CHEST").about(texts.importPvxAbout().toArray(String[]::new)))
                .source(ImportSource.of(AXVAULTS, "AxVaults", context -> readAxVaults(core, context))
                        .icon("ENDER_CHEST").about(texts.importAxAbout().toArray(String[]::new)));
    }

    // ------------------------------------------------------------------ readers

    private static ImportPlan readPlayerVaultsX(ExyliaPlayerVaults core, ImportContext context) throws Exception {
        Path folder = context.requireFolder();
        Path newvaults = folder.resolve("newvaults");
        if (!Files.isDirectory(newvaults)) {
            ImportPlan.Builder legacy = ImportPlan.builder();
            for (String old : List.of("base64vaults", "uuidvaults", "oldVaultsData")) {
                if (Files.isDirectory(folder.resolve(old))) {
                    legacy.note(fill(VaultMessages.get().importNoteLegacy(), "%folder%", old));
                }
            }
            if (!legacy.build().notes().isEmpty()) return legacy.build();
            throw new NoSuchFileException(context.plugins().relativize(newvaults).toString());
        }
        return plan(core, PlayerVaultsXScan.scan(newvaults), List.of());
    }

    private static ImportPlan readAxVaults(ExyliaPlayerVaults core, ImportContext context) throws Exception {
        YamlConfiguration config = YamlConfiguration.loadConfiguration(context.require("config.yml").toFile());
        String type = config.getString("database.type", "h2").toLowerCase(Locale.ROOT);
        List<Map<String, Object>> rows;
        switch (type) {
            case "sqlite" -> {
                try (ForeignDatabase db = ForeignDatabase.sqlite(context.require("data.db"))) {
                    rows = db.rows(table(db));
                }
            }
            case "mysql" -> {
                try (ForeignDatabase db = ForeignDatabase.mysql(config.getString("database.address", "localhost"),
                        Integer.parseInt(config.getString("database.port", "3306").trim()),
                        config.getString("database.database", ""), config.getString("database.username", ""),
                        config.getString("database.password", ""))) {
                    rows = db.rows(table(db));
                }
            }
            default -> {
                // H2 is AxVaults' default: jdbc:h2:./plugins/AxVaults/data;mode=MySQL, no user.
                try (ForeignDatabase db = ForeignDatabase.h2(context.require("data.mv.db"))) {
                    rows = db.rows(table(db));
                } catch (java.sql.SQLException unreadable) {
                    // Still locked by a running AxVaults, or written by an H2 older than the server's driver.
                    return ImportPlan.builder().note(fill(VaultMessages.get().importNoteDatabase(), "%type%", type))
                            .note(fill(VaultMessages.get().importNoteH2(), "%error%", String.valueOf(unreadable.getMessage())))
                            .build();
                }
            }
        }
        return plan(core, AxVaultsScan.scan(rows), List.of(fill(VaultMessages.get().importNoteDatabase(), "%type%", type)));
    }

    private static String table(ForeignDatabase db) throws Exception {
        String table = db.table(AxVaultsScan.TABLE);
        if (table == null) throw new NoSuchFileException(AxVaultsScan.TABLE);
        return table;
    }

    private static ImportPlan plan(ExyliaPlayerVaults core, Scan scan, List<String> notes) {
        VaultsManager vaults = core.getVaults();
        VaultSettings.Vaults settings = VaultSettings.get().vaults();
        Function<UUID, String> names = uuid -> {
            String name = Bukkit.getOfflinePlayer(uuid).getName();
            return name == null ? uuid.toString() : name;
        };
        ImportPlan.Builder builder = prepare(scan, owner -> vaults.usedByNumber(owner).get(30, TimeUnit.SECONDS),
                VaultFormats::stacks, names, VaultMessages.get(), VaultsManager.MAX_SLOTS, settings.defaultRows() * 9, settings.maxAmount(),
                ready -> run -> write(core, run, ready, names));
        notes.forEach(builder::note);
        return builder.build();
    }

    // ------------------------------------------------------------------ plan

    /**
     * Decides what is imported and what is left out; touches nothing.
     *
     * @param maxSlots  the largest vault this plugin stores
     * @param defaultSlots how many slots a player's vault has here by default
     * @param maxNumber the largest vault number a player may open here
     * @param writer    builds the write for the vaults that passed
     */
    public static ImportPlan.Builder prepare(Scan scan, Existing existing, Stacks stacks, Function<UUID, String> names,
                                             VaultMessages texts, int maxSlots, int defaultSlots, int maxNumber,
                                             Function<List<Ready>, ImportWriter> writer) {
        ImportPlan.Builder plan = ImportPlan.builder();
        List<Ready> ready = new ArrayList<>();
        Set<UUID> owners = new LinkedHashSet<>();
        Map<UUID, Map<Integer, Integer>> here = new HashMap<>();
        long empty = 0;
        long stacksFound = 0;
        long beyond = 0;
        boolean overflow = false;

        for (Scan.Problem problem : scan.problems()) {
            if (problem.number() > 0) {
                plan.skipped(fill(texts.importSkipUnreadable(), "%player%", who(problem.owner(), names),
                        "%number%", String.valueOf(problem.number()), "%detail%", problem.detail()));
            } else {
                plan.skipped(fill(texts.importSkipFile(), "%file%", problem.file(), "%detail%", problem.detail()));
            }
        }

        for (StoredVault vault : scan.vaults()) {
            String player = names.apply(vault.owner());
            String number = String.valueOf(vault.number());
            if (vault.used() == 0) {
                empty++;
                continue;
            }
            if (vault.slots().size() > maxSlots) {
                plan.skipped(fill(texts.importSkipTooBig(), "%player%", player, "%number%", number,
                        "%size%", String.valueOf(vault.slots().size()), "%max%", String.valueOf(maxSlots)));
                continue;
            }
            Map<Integer, Integer> used;
            try {
                used = here.computeIfAbsent(vault.owner(), owner -> {
                    try {
                        return existing.used(owner);
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                });
            } catch (IllegalStateException failure) {
                plan.skipped(fill(texts.importSkipUnreadable(), "%player%", player, "%number%", number,
                        "%detail%", "the vaults already here could not be read"));
                continue;
            }
            if (used.getOrDefault(vault.number(), 0) > 0) {
                plan.skipped(fill(texts.importSkipOccupied(), "%player%", player, "%number%", number));
                continue;
            }
            ItemStack[] converted;
            try {
                converted = stacks.of(vault.slots());
            } catch (BadVault bad) {
                plan.skipped(fill(texts.importSkipUnreadable(), "%player%", player, "%number%", number, "%detail%", bad.getMessage()));
                continue;
            }
            ready.add(new Ready(vault.owner(), vault.number(), converted, vault.icon(), vault.used()));
            owners.add(vault.owner());
            stacksFound += vault.used();
            if (vault.number() > maxNumber) beyond++;
            overflow |= vault.slots().size() > defaultSlots;
        }

        plan.found(texts.importLabelVaults(), ready.size());
        plan.found(texts.importLabelPlayers(), owners.size());
        plan.found(texts.importLabelStacks(), stacksFound);
        if (empty > 0) plan.note(fill(texts.importNoteEmpty(), "%count%", String.valueOf(empty)));
        if (beyond > 0) plan.note(fill(texts.importNoteBeyond(), "%count%", String.valueOf(beyond), "%max%", String.valueOf(maxNumber)));
        if (overflow) plan.note(texts.importNoteOverflow());
        if (!ready.isEmpty()) plan.writes(writer.apply(List.copyOf(ready)));
        return plan;
    }

    // ------------------------------------------------------------------ write

    private static void write(ExyliaPlayerVaults core, ImportRun run, List<Ready> ready, Function<UUID, String> names) throws Exception {
        VaultMessages texts = VaultMessages.get();
        Set<UUID> owners = new LinkedHashSet<>();
        long done = 0;
        for (Ready vault : ready) {
            String player = names.apply(vault.owner());
            String number = String.valueOf(vault.number());
            VaultsManager.Replaced result;
            try {
                result = core.getVaults().fillEmpty(vault.owner(), vault.number(), vault.stacks(), run.sender().getName())
                        .get(30, TimeUnit.SECONDS);
            } catch (Exception failure) {
                result = VaultsManager.Replaced.FAILED;
            }
            switch (result) {
                case DONE -> {
                    run.wrote(texts.importLabelVaults(), 1);
                    run.wrote(texts.importLabelStacks(), vault.used());
                    if (owners.add(vault.owner())) run.wrote(texts.importLabelPlayers(), 1);
                    icon(core, vault);
                }
                case OCCUPIED -> run.note(fill(texts.importSkipOccupied(), "%player%", player, "%number%", number));
                case IN_USE -> run.note(fill(texts.importSkipInUse(), "%player%", player, "%number%", number));
                case FAILED -> run.note(fill(texts.importSkipFailed(), "%player%", player, "%number%", number));
            }
            run.progress(++done, ready.size());
        }
    }

    /** Gives the vault the source's icon, unless its owner already picked one here. */
    private static void icon(ExyliaPlayerVaults core, Ready vault) {
        if (vault.icon() == null) return;
        Material material = Material.matchMaterial(vault.icon());
        if (material == null || !material.isItem() || material.isAir()) return;
        try {
            var looks = core.getLooks().of(vault.owner()).get(30, TimeUnit.SECONDS);
            var current = looks.get(vault.number());
            if (current != null && current.icon() != null) return;
            core.getLooks().icon(vault.owner(), vault.number(), material.name()).get(30, TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // The items are in; a missing icon is not worth failing the import for.
        }
    }

    private static String who(String owner, Function<UUID, String> names) {
        if (owner == null) return "?";
        try {
            return names.apply(UUID.fromString(owner));
        } catch (IllegalArgumentException notUuid) {
            return owner;
        }
    }

    /** Replaces {@code %key%} pairs given as key, value, key, value. */
    static String fill(String text, String... pairs) {
        for (int i = 0; i + 1 < pairs.length; i += 2) text = text.replace(pairs[i], pairs[i + 1]);
        return text;
    }
}
