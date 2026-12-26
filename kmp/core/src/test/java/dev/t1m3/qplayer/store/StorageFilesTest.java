package dev.t1m3.qplayer.store;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StorageFilesTest {
    @Rule public TemporaryFolder temporary = new TemporaryFolder();

    @Test
    public void writeBytesAtomicOwnerOnlyPersistsContentAndCleansPending() throws Exception {
        Path target = temporary.newFolder("creds").toPath().resolve("secret.bin");
        byte[] first = "token-v1".getBytes(StandardCharsets.UTF_8);
        StorageFiles.writeBytesAtomic(target, first, true);
        assertTrue(Files.exists(target));
        assertArrayEquals(first, Files.readAllBytes(target));
        assertFalse(Files.exists(StorageFiles.pendingPath(target)));

        byte[] second = "token-v2".getBytes(StandardCharsets.UTF_8);
        StorageFiles.writeBytesAtomic(target, second, true);
        assertArrayEquals(second, Files.readAllBytes(target));
        assertFalse(Files.exists(StorageFiles.pendingPath(target)));
    }
}
