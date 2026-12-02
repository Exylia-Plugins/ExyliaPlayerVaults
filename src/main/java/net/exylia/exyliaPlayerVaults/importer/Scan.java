package net.exylia.exyliaPlayerVaults.importer;

import java.util.ArrayList;
import java.util.List;

/**
 * What reading a source's storage found: the vaults it could decode and the
 * entries it could not, each with its reason.
 *
 * @param vaults   decoded vaults, empty ones included
 * @param problems entries that could not be decoded (a file, or a vault of a player)
 */
public record Scan(List<StoredVault> vaults, List<Problem> problems) {

    /**
     * An entry that could not be read.
     *
     * @param file   the file or table row it is in
     * @param number the vault number, or {@code 0} when the whole file is meant
     * @param owner  the owner's UUID text when known, else {@code null}
     * @param detail why, in plain words
     */
    public record Problem(String file, int number, String owner, String detail) {
    }

    public static Scan empty() {
        return new Scan(new ArrayList<>(), new ArrayList<>());
    }
}
