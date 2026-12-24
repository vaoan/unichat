package app.unichat.service.pages;

import app.unichat.api.CloudSync;
import app.unichat.api.VaultView;
import app.unichat.service.FakeCloud;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/** The vault as last read: only the last read asked lands, and it's read again only when the cloud says it changed. */
class VaultReadsTest {
    private static final VaultView OPEN = new VaultView(CloudSync.VaultState.OPEN, Set.of(), List.of(), false);
    private final FakeCloud cloud = new FakeCloud();
    private final List<CompletableFuture<VaultView>> asked = new CopyOnWriteArrayList<>();
    private final VaultReads reads = new VaultReads();
    private final AtomicInteger told = new AtomicInteger();

    VaultReadsTest() {
        cloud.vaultViews(() -> {
            CompletableFuture<VaultView> f = new CompletableFuture<>();
            asked.add(f);
            return f;
        });
    }

    @Test
    void onlyTheLastReadAskedDraws() {
        reads.read(cloud, told::incrementAndGet);
        reads.read(cloud, told::incrementAndGet);
        asked.get(1).complete(OPEN);
        asked.get(0).complete(VaultView.NONE); // older, and later
        assertEquals(OPEN, reads.view());
        assertEquals(1, told.get(), "told once: the old answer draws nothing");
    }

    @Test
    void itsReadAgainOnlyWhenTheCloudSaysTheVaultChanged() {
        reads.readIfStale(cloud, told::incrementAndGet);
        reads.readIfStale(cloud, told::incrementAndGet);
        assertEquals(1, asked.size(), "nothing read yet: once, not again while on its way");
        assertNull(reads.view());
        asked.getFirst().complete(VaultView.NONE);
        cloud.status(status(CloudSync.VaultState.NONE));
        reads.readIfStale(cloud, told::incrementAndGet);
        assertEquals(1, asked.size(), "as read: not again");
        cloud.status(status(CloudSync.VaultState.OPEN));
        reads.readIfStale(cloud, told::incrementAndGet);
        assertEquals(2, asked.size(), "the cloud says otherwise: read again");
    }

    @Test
    void aFailedReadSaysWhyAndANoticeHoldsOnlyForItsState() {
        reads.read(cloud, told::incrementAndGet);
        asked.getFirst().completeExceptionally(new java.io.IOException("sin red"));
        assertEquals("sin red", reads.unreadable());
        reads.read(cloud, told::incrementAndGet);
        asked.get(1).complete(VaultView.NONE);
        assertNull(reads.unreadable());
        reads.notice("quedó una parte", CloudSync.VaultState.NONE);
        assertEquals("quedó una parte", reads.notice());
        reads.read(cloud, told::incrementAndGet);
        asked.get(2).complete(OPEN);
        assertNull(reads.notice(), "another state since: no longer what it's about");
    }

    private static CloudSync.Status status(CloudSync.VaultState vault) {
        return new CloudSync.Status(true, null, null, 0, 0, null, 0, null, 0, null, vault, CloudSync.Moving.NONE, null);
    }
}
