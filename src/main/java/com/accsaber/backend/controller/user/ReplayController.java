package com.accsaber.backend.controller.user;

import java.io.IOException;
import java.io.InputStream;
import java.time.Instant;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.score.ReplayFile;
import com.accsaber.backend.service.score.ReplayService;

import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/users")
@RequiredArgsConstructor
@Tag(name = "Players")
public class ReplayController {

    private final ReplayService replayService;

    @Operation(summary = "Replay of a play", description = "endedAt works like on the play itself. Private plays "
            + "keep their replay private too.")
    @GetMapping("/{userId}/plays/{endedAt}/replay")
    public ResponseEntity<byte[]> getReplay(
            @PathVariable Long userId,
            @PathVariable Instant endedAt,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return download(userId + "-" + endedAt.getEpochSecond() + ".racc",
                replayService.read(userId, endedAt, PlayerUserDetails.idOrNull(principal)));
    }

    @Operation(summary = "Replay for a viewer", description = "Use dat for ChroViewer and tarf for BL Replayer. "
            + "bsor works on both, you just lose the colors and HSV.")
    @GetMapping("/{userId}/plays/{endedAt}/replay.{file}")
    public ResponseEntity<byte[]> getViewerReplay(
            @PathVariable Long userId,
            @PathVariable Instant endedAt,
            @PathVariable ReplayFile file,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return download(userId + "-" + endedAt.getEpochSecond() + "." + file,
                replayService.readAs(file, userId, endedAt, PlayerUserDetails.idOrNull(principal)));
    }

    @Hidden
    @PutMapping(path = "/me/plays/{endedAt}/replay", consumes = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public ResponseEntity<Void> putReplay(
            @PathVariable Instant endedAt,
            InputStream body,
            @AuthenticationPrincipal PlayerUserDetails principal) throws IOException {
        replayService.store(principal, endedAt, body);
        return ResponseEntity.noContent().build();
    }

    private static ResponseEntity<byte[]> download(String fileName, byte[] file) {
        return ResponseEntity.ok()
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + fileName + "\"")
                .body(file);
    }
}
