package com.accsaber.backend.service.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.accsaber.backend.config.ReplayStorageConfig;

import software.amazon.awssdk.services.s3.S3Client;

@Tag("integration")
@Testcontainers
class ReplayStoreTest {

    @Container
    private static final GenericContainer<?> S3 = new GenericContainer<>("adobe/s3mock:5.2.3").withExposedPorts(9090);

    @Test
    void replayIsReadBackByteForByteUntilItIsDeleted() {
        S3Client client = new ReplayStorageConfig().replayS3Client(
                "http://" + S3.getHost() + ":" + S3.getMappedPort(9090), "key", "secret");
        client.createBucket(request -> request.bucket("replays"));
        ReplayStore store = new ReplayStore(client, "replays");
        UUID id = UUID.randomUUID();
        byte[] replay = { 'R', 'A', 'C', 'C', 1, -1, 0, 13, 10 };

        store.write(id, replay);
        assertThat(store.read(id)).contains(replay);

        store.delete(id);
        assertThat(store.read(id)).isEmpty();
    }
}
