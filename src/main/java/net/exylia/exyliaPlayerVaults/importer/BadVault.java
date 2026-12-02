package net.exylia.exyliaPlayerVaults.importer;

/** A vault, or an item in it, that cannot be read exactly; the whole vault is left out and the reason listed. */
public final class BadVault extends Exception {

    public BadVault(String reason) {
        super(reason);
    }

    public BadVault(String reason, Throwable cause) {
        super(reason, cause);
    }
}
