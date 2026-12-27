package com.accsaber.backend.controller.user;

import java.time.LocalDate;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.response.mission.MapOfTheDayResponse;
import com.accsaber.backend.model.dto.response.mission.MapOfTheDayScoreResponse;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.mission.MapOfTheDayQueryService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/missions/map-of-the-day")
@RequiredArgsConstructor
@Tag(name = "Missions and Events")
public class MapOfTheDayController {

    private final MapOfTheDayQueryService queryService;

    @Operation(summary = "Map of the day", description = "Changes at 4AM server time. xp is what everyone gets if "
            + "the day ended now. Signed in, you get finished.")
    @GetMapping
    public ResponseEntity<MapOfTheDayResponse> today(@AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(queryService.today(PlayerUserDetails.idOrNull(principal)));
    }

    @Operation(summary = "Past maps of the day", description = "Newest first, xp is what everyone got.")
    @GetMapping("/history")
    public ResponseEntity<Page<MapOfTheDayResponse>> history(@AuthenticationPrincipal PlayerUserDetails principal,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(queryService.history(PlayerUserDetails.idOrNull(principal), pageable));
    }

    @Operation(summary = "Leaderboard of one day", description = "Everyone's best score from that day only.")
    @GetMapping("/{day}/leaderboard")
    public ResponseEntity<Page<MapOfTheDayScoreResponse>> leaderboard(@PathVariable LocalDate day,
            @PageableDefault(size = 20) Pageable pageable) {
        return ResponseEntity.ok(queryService.leaderboard(day, pageable));
    }
}
