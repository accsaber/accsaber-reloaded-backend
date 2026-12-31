package com.accsaber.backend.controller.user;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.response.mission.MissionResponse;
import com.accsaber.backend.model.entity.mission.MissionPool;
import com.accsaber.backend.model.entity.mission.UserMission;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.security.RequiresScope;
import com.accsaber.backend.service.mission.MissionMapper;
import com.accsaber.backend.service.mission.MissionQueryService;
import com.accsaber.backend.service.mission.MissionRerollService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/users/me/missions")
@RequiredArgsConstructor
@Tag(name = "Missions and Events")
public class MissionController {

    private final MissionQueryService missionQueryService;
    private final MissionRerollService missionRerollService;

    @Operation(summary = "Your missions", description = "Dailies reset at 4AM server time, weeklies on Monday. "
            + "completed=true gives finished ones, pool only filters the active list. Your clan skill missions "
            + "only show with pool=clan.")
    @RequiresScope(ApplicationScope.MISSIONS_READ)
    @GetMapping
    public ResponseEntity<List<MissionResponse>> listMine(
            @AuthenticationPrincipal PlayerUserDetails principal,
            @RequestParam(defaultValue = "false") boolean completed,
            @RequestParam(required = false) MissionPool pool) {
        Long userId = PlayerUserDetails.require(principal).getUserId();
        List<UserMission> missions = resolveMissions(userId, completed, pool);
        return ResponseEntity.ok(missions.stream().map(MissionMapper::from).toList());
    }

    @Operation(summary = "Rerolls you have left", description = "You get 3 a week, back on Monday at 4AM server time.")
    @GetMapping("/rerolls")
    public ResponseEntity<Integer> rerollsLeft(@AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(missionRerollService.rerollsLeft(PlayerUserDetails.require(principal).getUserId()));
    }

    @Operation(summary = "Reroll a mission", description = "Swaps an unfinished daily or weekly for a random one. "
            + "The difficulty and the item stay, your progress doesn't.")
    @PostMapping("/{missionId}/reroll")
    public ResponseEntity<MissionResponse> reroll(@AuthenticationPrincipal PlayerUserDetails principal,
            @PathVariable UUID missionId) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(missionRerollService.reroll(PlayerUserDetails.require(principal).getUserId(), missionId));
    }

    private List<UserMission> resolveMissions(Long userId, boolean completed, MissionPool pool) {
        if (completed) {
            return missionQueryService.listCompleted(userId);
        }
        return pool == null
                ? missionQueryService.listActive(userId)
                : missionQueryService.listActiveByPool(userId, pool);
    }
}
