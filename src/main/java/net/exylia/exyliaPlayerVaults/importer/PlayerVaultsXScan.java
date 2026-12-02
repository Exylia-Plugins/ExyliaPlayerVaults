package net.exylia.exyliaPlayerVaults.importer;

import org.bukkit.configuration.file.YamlConfiguration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Reads PlayerVaultsX's {@code plugins/PlayerVaults/newvaults/<uuid>.yml}: one
 * file per player, one {@code vault<N>} key per vault.
 *
 * <p>Format read from drtshock/PlayerVaultsX 4.4.15 ({@code VaultManager},
 * {@code CardboardBoxSerialization}), see {@link VaultFormats}.
 */
public final class PlayerVaultsXScan {

    private PlayerVaultsXScan() {
        throw new AssertionError("No instances.");
    }

    /** Reads every player file in {@code newvaults}. */
    public static Scan scan(Path newvaults) throws IOException {
        Scan scan = Scan.empty();
        List<Path> files;
        try (Stream<Path> list = Files.list(newvaults)) {
            files = list.filter(Files::isRegularFile).sorted().toList();
        }
        for (Path file : files) {
            String name = file.getFileName().toString();
            if (!name.toLowerCase(Locale.ROOT).endsWith(".yml")) continue;
            UUID owner;
            try {
                owner = UUID.fromString(name.substring(0, name.length() - 4));
            } catch (IllegalArgumentException notUuid) {
                scan.problems().add(new Scan.Problem(name, 0, null, "the file name is not a player UUID"));
                continue;
            }
            YamlConfiguration yaml = new YamlConfiguration();
            try {
                yaml.loadFromString(Files.readString(file));
            } catch (Exception failure) {
                scan.problems().add(new Scan.Problem(name, 0, owner.toString(), "the file is not valid YAML (" + failure.getMessage() + ")"));
                continue;
            }
            for (String key : yaml.getKeys(false)) {
                int number = vaultNumber(key);
                if (number < 1) {
                    scan.problems().add(new Scan.Problem(name, 0, owner.toString(), "unknown key '" + key + "'"));
                    continue;
                }
                String stored = yaml.isString(key) ? yaml.getString(key) : null;
                if (stored == null) {
                    scan.problems().add(new Scan.Problem(name, number, owner.toString(),
                            "vault" + number + " is not stored as text; it is in PlayerVaults' oldest format, which PlayerVaultsX converts when it starts"));
                    continue;
                }
                if (stored.isBlank()) {
                    scan.vaults().add(new StoredVault(owner, number, List.of(), null, name));
                    continue;
                }
                try {
                    scan.vaults().add(new StoredVault(owner, number, VaultFormats.playerVaultsX(stored), null, name));
                } catch (BadVault bad) {
                    scan.problems().add(new Scan.Problem(name, number, owner.toString(), bad.getMessage()));
                }
            }
        }
        return scan;
    }

    /** {@code vault12} gives 12; anything else gives 0. */
    static int vaultNumber(String key) {
        if (!key.startsWith("vault") || key.length() == 5) return 0;
        try {
            return Math.max(0, Integer.parseInt(key.substring(5)));
        } catch (NumberFormatException notNumber) {
            return 0;
        }
    }
}
