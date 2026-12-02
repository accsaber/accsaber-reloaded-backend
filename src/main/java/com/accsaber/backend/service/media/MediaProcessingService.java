package com.accsaber.backend.service.media;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.time.Instant;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.reactive.function.client.ExchangeStrategies;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.reactive.function.client.WebClientResponseException;

import jakarta.annotation.PostConstruct;

import com.accsaber.backend.config.CdnProperties;
import com.accsaber.backend.exception.ValidationException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class MediaProcessingService {

    public static final Set<String> ALLOWED_MIME = Set.of(
            "image/png", "image/jpeg", "image/jpg", "image/webp", "image/avif", "image/gif");

    private static final Set<String> AVIF_BRANDS = Set.of("avif", "avis", "mif1", "msf1");

    private final CdnProperties cdn;
    private WebClient downloadClient;

    @PostConstruct
    void initDownloadClient() {
        int bufferBytes = (int) Math.min(cdn.getMaxUploadBytes(), Integer.MAX_VALUE);
        ExchangeStrategies strategies = ExchangeStrategies.builder()
                .codecs(c -> c.defaultCodecs().maxInMemorySize(bufferBytes))
                .build();
        this.downloadClient = WebClient.builder()
                .exchangeStrategies(strategies)
                .build();
    }

    public String storeImage(MultipartFile file, String subdir, String key) {
        return storeImage(file, subdir, key, MediaFormat.WEBP);
    }

    public String storeImage(MultipartFile file, String subdir, String key, MediaFormat format) {
        return storeImage(file, subdir, key, format, cdn.getUploadMaxDimension());
    }

    public String storeImage(MultipartFile file, String subdir, String key, MediaFormat format, int maxDim) {
        validate(file);
        return encodeAndPublish(
                subdir,
                key,
                suffixFor(file),
                tempInput -> {
                    file.transferTo(tempInput.toFile());
                    requireImageMagic(tempInput);
                },
                maxDim,
                format);
    }

    public String storeFromUrl(String sourceUrl, String subdir, String key, MediaFormat format, int maxDim) {
        if (sourceUrl == null || sourceUrl.isBlank()) {
            throw new MediaProcessingException("Source URL is required");
        }
        return encodeAndPublish(
                subdir,
                key,
                suffixFromUrl(sourceUrl),
                tempInput -> downloadTo(sourceUrl, tempInput),
                maxDim,
                format);
    }

    public String storeRawFromUrl(String sourceUrl, String subdir, String fileName) {
        Path temp = null;
        try {
            Path directory = baseDir(subdir);
            Files.createDirectories(directory);
            temp = Files.createTempFile("cdn-in-", ".bin");
            downloadTo(sourceUrl, temp);
            Path target = directory.resolve(fileName);
            atomicMove(temp, target);
            makeWorldReadable(target);
            return cdn.getBaseUrl() + "/" + subdir + "/" + fileName;
        } catch (IOException e) {
            log.error("CDN store I/O failure for {}/{}", subdir, fileName, e);
            throw new MediaProcessingException("Failed to store file");
        } finally {
            deleteQuietly(temp);
        }
    }

    public boolean fileExistsAndNonEmpty(String subdir, String key, MediaFormat format) {
        try {
            return Files.readAttributes(baseDir(subdir).resolve(key + format.extension),
                    BasicFileAttributes.class).size() > 0;
        } catch (IOException e) {
            return false;
        }
    }

    public boolean fileExistsAndNonEmpty(String subdir, String key) {
        return fileExistsAndNonEmpty(subdir, key, MediaFormat.AVIF)
                || fileExistsAndNonEmpty(subdir, key, MediaFormat.WEBP);
    }

    public void deleteIfExists(String subdir, String key) {
        for (MediaFormat format : MediaFormat.values()) {
            deletePathIfExists(baseDir(subdir).resolve(key + format.extension));
        }
    }

    private void deletePathIfExists(Path target) {
        try {
            Files.deleteIfExists(target);
        } catch (IOException e) {
            log.warn("failed to delete CDN file {}", target, e);
        }
    }

    private String encodeAndPublish(String subdir, String key, String inputSuffix, InputPopulator populator,
            int maxDim, MediaFormat requestedFormat) {
        Path baseDir = baseDir(subdir);
        Path tempInput = null;
        Path tempOutput = null;
        try {
            Files.createDirectories(baseDir);
            tempInput = Files.createTempFile("cdn-in-", inputSuffix);
            populator.populate(tempInput);

            boolean animated = sourcePageCount(tempInput) > 1;
            MediaFormat format = resolveFormat(requestedFormat, animated);
            tempOutput = Files.createTempFile("cdn-out-", format.extension);
            try {
                encode(format, tempInput, tempOutput, animated, maxDim);
            } catch (MediaProcessingException e) {
                if (format != MediaFormat.GIF) {
                    throw e;
                }
                log.info("GIF encode unavailable for {}/{}, falling back to a single frame PNG", subdir, key);
                deleteQuietly(tempOutput);
                format = MediaFormat.PNG;
                tempOutput = Files.createTempFile("cdn-out-", format.extension);
                encode(format, tempInput, tempOutput, false, maxDim);
            }
            Path target = baseDir.resolve(key + format.extension);
            atomicMove(tempOutput, target);
            makeWorldReadable(target);
            return cdn.getBaseUrl() + "/" + subdir + "/" + key + format.extension
                    + "?v=" + Instant.now().getEpochSecond();
        } catch (IOException e) {
            log.error("CDN store I/O failure for {}/{}", subdir, key, e);
            throw new MediaProcessingException("Failed to store image");
        } finally {
            deleteQuietly(tempInput);
            deleteQuietly(tempOutput);
        }
    }

    private static MediaFormat resolveFormat(MediaFormat requested, boolean animated) {
        return switch (requested) {
            case AVIF -> animated ? MediaFormat.WEBP : MediaFormat.AVIF;
            case GIF -> animated ? MediaFormat.GIF : MediaFormat.PNG;
            default -> requested;
        };
    }

    private void encode(MediaFormat format, Path input, Path output, boolean animated, int maxDim) {
        switch (format) {
            case AVIF -> runVipsAvif(input, output, animated, maxDim);
            case PNG -> runVipsPng(input, output, animated, maxDim);
            case GIF -> runVipsGif(input, output, animated, maxDim);
            default -> runVipsWebp(input, output, animated, maxDim);
        }
    }

    private int sourcePageCount(Path input) {
        try {
            String header = Paths.get(cdn.getVipsBinary()).resolveSibling("vipsheader").toString();
            ProcessBuilder pb = new ProcessBuilder(header, "-f", "n-pages", input.toString());
            pb.environment().put("VIPS_CONCURRENCY", "1");
            pb.environment().put("VIPS_BLOCK_UNTRUSTED", "1");
            pb.redirectErrorStream(true);
            Process proc = pb.start();
            byte[] out = proc.getInputStream().readAllBytes();
            if (!proc.waitFor(5, TimeUnit.SECONDS)) {
                proc.destroyForcibly();
                return 1;
            }
            if (proc.exitValue() != 0) return 1;
            return Integer.parseInt(new String(out).trim());
        } catch (IOException | InterruptedException | NumberFormatException e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            return 1;
        }
    }

    private void atomicMove(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException atomicFailure) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void makeWorldReadable(Path file) {
        try {
            Set<PosixFilePermission> perms = PosixFilePermissions.fromString("rw-r--r--");
            Files.setPosixFilePermissions(file, perms);
        } catch (UnsupportedOperationException | IOException e) {
            log.debug("could not set POSIX perms on {}: {}", file, e.getMessage());
        }
    }

    public int repairAllPermissions() {
        Path root = Paths.get(cdn.getStoragePath()).toAbsolutePath().normalize();
        if (!Files.isDirectory(root)) {
            log.warn("CDN storage path is not a directory: {}", root);
            return 0;
        }
        Set<PosixFilePermission> filePerms = PosixFilePermissions.fromString("rw-r--r--");
        Set<PosixFilePermission> dirPerms = PosixFilePermissions.fromString("rwxr-xr-x");
        int[] repaired = {0};
        try (var stream = Files.walk(root)) {
            stream.forEach(p -> {
                try {
                    Set<PosixFilePermission> current = Files.getPosixFilePermissions(p);
                    Set<PosixFilePermission> wanted = Files.isDirectory(p) ? dirPerms : filePerms;
                    if (!current.equals(wanted)) {
                        Files.setPosixFilePermissions(p, wanted);
                        repaired[0]++;
                    }
                } catch (UnsupportedOperationException | IOException e) {
                    log.debug("could not repair perms on {}: {}", p, e.getMessage());
                }
            });
        } catch (IOException e) {
            log.error("CDN permission repair failed walking {}", root, e);
        }
        log.info("CDN permission repair: {} entries updated under {}", repaired[0], root);
        return repaired[0];
    }

    private Path baseDir(String subdir) {
        return Paths.get(cdn.getStoragePath(), subdir).toAbsolutePath().normalize();
    }

    private void downloadTo(String sourceUrl, Path target) throws IOException {
        byte[] body;
        try {
            body = downloadClient.get()
                    .uri(URI.create(sourceUrl))
                    .accept(MediaType.ALL)
                    .retrieve()
                    .bodyToMono(byte[].class)
                    .block(Duration.ofMillis(cdn.getEncodeTimeoutMs()));
        } catch (WebClientResponseException e) {
            int code = e.getStatusCode().value();
            if (code == 429) {
                throw new MediaProcessingException(
                        "Upstream rate-limited (429): " + sourceUrl, e);
            }
            if (code >= 400 && code < 500) {
                throw new MediaUnavailableException(
                        "Upstream returned " + code + ": " + sourceUrl, e);
            }
            throw new MediaProcessingException("Failed to download remote image: " + sourceUrl, e);
        } catch (RuntimeException e) {
            throw new MediaProcessingException("Failed to download remote image: " + sourceUrl, e);
        }
        if (body == null || body.length == 0) {
            throw new MediaUnavailableException("Remote image is empty: " + sourceUrl);
        }
        if (body.length > cdn.getMaxUploadBytes()) {
            throw new MediaProcessingException("Remote image exceeds max upload size");
        }
        Files.write(target, body);
    }

    private void runVipsWebp(Path input, Path output, boolean animated, int maxDim) {
        String outputArg = output + "[Q=" + cdn.getWebpQuality()
                + ",effort=" + cdn.getWebpEffort() + "]";
        encodeWithFallback(input, outputArg, animated, maxDim, "WebP");
    }

    private void runVipsAvif(Path input, Path output, boolean animated, int maxDim) {
        String outputArg = output + "[Q=" + cdn.getAvifQuality()
                + ",compression=av1,effort=" + cdn.getAvifEffort() + "]";
        encodeWithFallback(input, outputArg, animated, maxDim, "AVIF");
    }

    private void runVipsPng(Path input, Path output, boolean animated, int maxDim) {
        String outputArg = output + "[compression=" + cdn.getPngCompression() + "]";
        encodeWithFallback(input, outputArg, animated, maxDim, "PNG");
    }

    private void runVipsGif(Path input, Path output, boolean animated, int maxDim) {
        encodeWithFallback(input, output.toString(), animated, maxDim, "GIF");
    }

    private void encodeWithFallback(Path input, String outputArg, boolean animated, int maxDim, String label) {
        if (animated) {
            try {
                runVips(input + "[n=-1]", outputArg, maxDim);
                return;
            } catch (MediaProcessingException e) {
                log.info("animated {} encode failed for {}, retrying single-frame", label, input);
            }
        }
        runVips(input.toString(), outputArg, maxDim);
    }

    private void runVips(String inputArg, String outputArg, int maxDim) {
        ProcessBuilder pb = new ProcessBuilder(
                cdn.getVipsBinary(),
                "thumbnail",
                inputArg,
                outputArg,
                String.valueOf(maxDim),
                "--size=down");
        pb.environment().put("VIPS_CONCURRENCY", "1");
        pb.environment().put("VIPS_BLOCK_UNTRUSTED", "1");
        pb.redirectErrorStream(true);
        Process proc = null;
        try {
            proc = pb.start();
            byte[] stdoutBytes = proc.getInputStream().readAllBytes();
            if (!proc.waitFor(cdn.getEncodeTimeoutMs(), TimeUnit.MILLISECONDS)) {
                proc.destroyForcibly();
                log.error("vips encode timed out after {}ms (input={}, max-dim={})",
                        cdn.getEncodeTimeoutMs(), inputArg, maxDim);
                throw new MediaProcessingException("Image encoding timed out");
            }
            int exit = proc.exitValue();
            if (exit != 0) {
                log.error("vips exited with {} encoding {} -> {}: {}",
                        exit, inputArg, outputArg, new String(stdoutBytes));
                throw new MediaProcessingException("Image could not be encoded");
            }
        } catch (IOException e) {
            log.error("vips invocation failed (binary={})", cdn.getVipsBinary(), e);
            throw new MediaProcessingException("Image encoder is unavailable");
        } catch (InterruptedException e) {
            if (proc != null) proc.destroyForcibly();
            Thread.currentThread().interrupt();
            throw new MediaProcessingException("Image encoding interrupted");
        }
    }

    private void validate(MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ValidationException("file", "is required");
        }
        if (file.getSize() > cdn.getMaxUploadBytes()) {
            throw new ValidationException("file", "exceeds max upload size of " + cdn.getMaxUploadBytes() + " bytes");
        }
        String mime = file.getContentType();
        if (mime == null || !ALLOWED_MIME.contains(mime.toLowerCase())) {
            throw new ValidationException("file", "unsupported media type: " + mime);
        }
    }

    private static void requireImageMagic(Path input) throws IOException {
        byte[] head;
        try (var in = Files.newInputStream(input)) {
            head = in.readNBytes(12);
        }
        if (!hasImageMagic(head)) {
            throw new ValidationException("file", "is not a PNG, JPEG, GIF, WebP or AVIF image");
        }
    }

    static boolean hasImageMagic(byte[] head) {
        return startsWith(head, 0, new byte[] { (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A })
                || startsWith(head, 0, new byte[] { (byte) 0xFF, (byte) 0xD8, (byte) 0xFF })
                || startsWith(head, 0, ascii("GIF87a"))
                || startsWith(head, 0, ascii("GIF89a"))
                || (startsWith(head, 0, ascii("RIFF")) && startsWith(head, 8, ascii("WEBP")))
                || (startsWith(head, 4, ascii("ftyp"))
                        && AVIF_BRANDS.stream().anyMatch(brand -> startsWith(head, 8, ascii(brand))));
    }

    private static byte[] ascii(String value) {
        return value.getBytes(StandardCharsets.US_ASCII);
    }

    private static boolean startsWith(byte[] data, int offset, byte[] prefix) {
        if (data.length < offset + prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[offset + i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private String suffixFor(MultipartFile file) {
        return suffixFromName(file.getOriginalFilename());
    }

    private String suffixFromUrl(String url) {
        int q = url.indexOf('?');
        return suffixFromName(q < 0 ? url : url.substring(0, q));
    }

    private String suffixFromName(String name) {
        if (name == null) return ".bin";
        int dot = name.lastIndexOf('.');
        int slash = name.lastIndexOf('/');
        if (dot < 0 || dot < slash || dot == name.length() - 1) return ".bin";
        String ext = name.substring(dot).toLowerCase();
        return ext.length() <= 6 ? ext : ".bin";
    }

    private void deleteQuietly(Path p) {
        if (p == null) return;
        try {
            Files.deleteIfExists(p);
        } catch (IOException ignored) {
        }
    }

    @FunctionalInterface
    private interface InputPopulator {
        void populate(Path target) throws IOException;
    }
}
