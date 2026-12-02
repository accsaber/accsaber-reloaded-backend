package com.accsaber.backend.service.media;

import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class AttachmentStore {

    private static final String SUBDIR = "chat";
    private static final int MAX_IMAGE_DIMENSION = 1600;
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("png", "jpg", "jpeg", "webp", "gif", "avif");
    private static final Set<String> RAW_EXTENSIONS = Set.of("zip", "dat", "json", "txt", "log", "bplist", "mp4",
            "webm", "mov", "mp3", "ogg", "wav", "pdf");

    private final MediaProcessingService mediaProcessingService;

    public String mirror(String sourceUrl) {
        String path = URI.create(sourceUrl).getPath();
        String name = path.substring(path.lastIndexOf('/') + 1).replaceAll("[^A-Za-z0-9._-]", "_");
        String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
        String key = UUID.randomUUID().toString();
        if (IMAGE_EXTENSIONS.contains(extension)) {
            return mediaProcessingService.storeFromUrl(sourceUrl, SUBDIR, key, MediaFormat.WEBP,
                    MAX_IMAGE_DIMENSION);
        }
        return mediaProcessingService.storeRawFromUrl(sourceUrl, SUBDIR + "/" + key,
                RAW_EXTENSIONS.contains(extension) ? name : name + ".bin");
    }
}
