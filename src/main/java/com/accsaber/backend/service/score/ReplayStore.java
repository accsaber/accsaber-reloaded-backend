package com.accsaber.backend.service.score;

import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;

@Slf4j
@Component
@RequiredArgsConstructor
class ReplayStore {

    private final S3Client replayS3Client;

    @Value("${accsaber.replays.bucket}")
    private final String bucket;

    void write(UUID id, byte[] replay) {
        replayS3Client.putObject(request -> request.bucket(bucket).key(id.toString()), RequestBody.fromBytes(replay));
    }

    Optional<byte[]> read(UUID id) {
        try {
            return Optional.of(replayS3Client
                    .getObjectAsBytes(request -> request.bucket(bucket).key(id.toString())).asByteArray());
        } catch (NoSuchKeyException e) {
            return Optional.empty();
        }
    }

    void delete(UUID id) {
        try {
            replayS3Client.deleteObject(request -> request.bucket(bucket).key(id.toString()));
        } catch (SdkException e) {
            log.warn("Could not delete replay {}", id, e);
        }
    }
}
