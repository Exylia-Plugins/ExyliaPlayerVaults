package net.exylia.exyliaPlayerVaults.importer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.nio.file.Paths;

/** Where the fixtures live: files written in the exact layout each source writes. */
final class ImporterFixtures {

    private ImporterFixtures() {
    }

    static byte[] bytes(String resource) throws IOException {
        try (InputStream in = ImporterFixtures.class.getResourceAsStream("/importer/" + resource)) {
            if (in == null) throw new IOException("Missing fixture " + resource);
            return in.readAllBytes();
        }
    }

    static Path dir(String resource) throws Exception {
        return Paths.get(ImporterFixtures.class.getResource("/importer/" + resource).toURI());
    }
}
