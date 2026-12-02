package net.exylia.exyliaPlayerVaults.importer;

import net.exylia.lib.database.ForeignDatabase;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Reads AxVaults' {@code axvaults_data} rows: {@code id} (the vault number, from 1),
 * {@code uuid}, {@code storage} (see {@link VaultFormats}) and {@code icon}
 * (a material name).
 *
 * <p>Format read from Artillex-Studios/AxVaults 2.16.1 and AxAPI's
 * {@code ItemArraySerializer}.
 */
public final class AxVaultsScan {

    /** The table every backend (SQLite, MySQL, H2) creates. */
    public static final String TABLE = "axvaults_data";

    private AxVaultsScan() {
        throw new AssertionError("No instances.");
    }

    /** Decodes rows already read from the table; column labels are lower case. */
    public static Scan scan(List<Map<String, Object>> rows) {
        Scan scan = Scan.empty();
        Map<String, Integer> seen = new HashMap<>();
        Set<String> doubled = new HashSet<>();
        for (Map<String, Object> row : rows) {
            String id = ForeignDatabase.text(row, "uuid") + "|" + ForeignDatabase.number(row, "id", -1);
            if (seen.merge(id, 1, Integer::sum) > 1) doubled.add(id);
        }
        for (Map<String, Object> row : rows) {
            String text = ForeignDatabase.text(row, "uuid");
            int number = (int) ForeignDatabase.number(row, "id", -1);
            String origin = TABLE + " #" + number + " " + text;
            UUID owner;
            try {
                owner = UUID.fromString(text == null ? "" : text.trim());
            } catch (IllegalArgumentException notUuid) {
                scan.problems().add(new Scan.Problem(origin, 0, null, "the owner '" + text + "' is not a UUID"));
                continue;
            }
            if (number < 1) {
                scan.problems().add(new Scan.Problem(origin, 0, owner.toString(), "the vault number " + number + " is not valid"));
                continue;
            }
            if (doubled.contains(text + "|" + number)) {
                scan.problems().add(new Scan.Problem(origin, number, owner.toString(), "the table holds this vault more than once, so which copy is right cannot be told"));
                continue;
            }
            byte[] blob = ForeignDatabase.bytes(row, "storage");
            String icon = ForeignDatabase.text(row, "icon");
            icon = icon == null || icon.isBlank() ? null : icon.trim().toUpperCase(Locale.ROOT);
            if (blob == null && row.get("storage") != null) {
                scan.problems().add(new Scan.Problem(origin, number, owner.toString(), "its stored contents cannot be read from the database"));
                continue;
            }
            try {
                scan.vaults().add(new StoredVault(owner, number, blob == null || blob.length == 0 ? List.of() : VaultFormats.axVaults(blob), icon, origin));
            } catch (BadVault bad) {
                scan.problems().add(new Scan.Problem(origin, number, owner.toString(), bad.getMessage()));
            }
        }
        return scan;
    }
}
