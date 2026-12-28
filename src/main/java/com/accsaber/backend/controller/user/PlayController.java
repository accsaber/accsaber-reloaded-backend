package com.accsaber.backend.controller.user;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springdoc.core.annotations.ParameterObject;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.score.PlayFilter;
import com.accsaber.backend.model.dto.response.score.CoachingResponse;
import com.accsaber.backend.model.dto.response.score.PlayDetailResponse;
import com.accsaber.backend.model.dto.response.score.PlayNoteResponse;
import com.accsaber.backend.model.dto.response.score.PlayResponse;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.coach.CoachService;
import com.accsaber.backend.service.score.PlayQueryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/users/{userId}/plays")
@RequiredArgsConstructor
@Tag(name = "Players")
public class PlayController {

    private final PlayQueryService playQueryService;
    private final CoachService coachService;

    @Operation(summary = "Plays", description = "Every attempt sent by the plugin, newest first. Filter by "
            + "mapDifficultyId and endType. With a mapDifficultyId you can also filter by fullCombo and by minAccuracy "
            + "and maxAccuracy from 0 to 1, or sort by accuracy. "
            + "Private ones only show if you're allowed to see them.")
    @GetMapping
    public ResponseEntity<Page<PlayResponse>> getPlays(
            @PathVariable Long userId,
            @RequestParam(required = false) UUID mapDifficultyId,
            @ParameterObject @ModelAttribute PlayFilter filter,
            @AuthenticationPrincipal PlayerUserDetails principal,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(playQueryService.findByUser(userId, mapDifficultyId, filter,
                PlayerUserDetails.idOrNull(principal), pageable));
    }

    @Operation(summary = "One play in detail", description = "endedAt is the play's own or a score's timeSet. "
            + "Cells add up the points by hand, position and direction. Cuts go from 115 to 100, with how many "
            + "each hand got and the most in a row.")
    @GetMapping("/{endedAt}")
    public ResponseEntity<PlayDetailResponse> getPlay(
            @PathVariable Long userId,
            @PathVariable Instant endedAt,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(playQueryService.findDetail(userId, endedAt, PlayerUserDetails.idOrNull(principal)));
    }

    @Operation(summary = "Every note of a play", description = "The points and swing of each note, in map order. "
            + "Bombs and chain links aren't in it, and if they quit you only get the notes they got to.")
    @GetMapping("/{endedAt}/notes")
    public ResponseEntity<List<PlayNoteResponse>> getPlayNotes(
            @PathVariable Long userId,
            @PathVariable Instant endedAt,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(playQueryService.findNotes(userId, endedAt, PlayerUserDetails.idOrNull(principal)));
    }

    @Operation(summary = "CoACCh on a play", description = "Supporters and staff only for now. top has the ids of the "
            + "findings to show first, and every note is its position in the list from /notes. cost is how much "
            + "accuracy it took from the play in percent, negative if it helped. Don't add them up, findings can share "
            + "the same notes.")
    @GetMapping("/{endedAt}/coaching")
    public ResponseEntity<CoachingResponse> getCoaching(
            @PathVariable Long userId,
            @PathVariable Instant endedAt,
            Authentication authentication) {
        return ResponseEntity.ok(coachService.coach(userId, endedAt, authentication));
    }
}
