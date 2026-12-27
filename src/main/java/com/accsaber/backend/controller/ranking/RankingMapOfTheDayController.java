package com.accsaber.backend.controller.ranking;

import java.time.LocalDate;
import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.mission.MapOfTheDayRequest;
import com.accsaber.backend.model.dto.response.mission.MapOfTheDayResponse;
import com.accsaber.backend.service.mission.MapOfTheDayQueryService;
import com.accsaber.backend.service.mission.MapOfTheDayService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/ranking/map-of-the-day")
@PreAuthorize("hasRole('RANKING')")
@RequiredArgsConstructor
@Tag(name = "Ranking")
public class RankingMapOfTheDayController {

    private final MapOfTheDayService mapOfTheDayService;
    private final MapOfTheDayQueryService queryService;

    @Operation(summary = "Maps set for upcoming days")
    @GetMapping
    public ResponseEntity<List<MapOfTheDayResponse>> upcoming() {
        return ResponseEntity.ok(queryService.upcoming());
    }

    @Operation(summary = "Set the map of an upcoming day", description = "Ranked maps only, from tomorrow on. Days "
            + "nobody sets get a random one.")
    @PutMapping("/{day}")
    public ResponseEntity<MapOfTheDayResponse> schedule(@PathVariable LocalDate day,
            @Valid @RequestBody MapOfTheDayRequest request) {
        return ResponseEntity.ok(mapOfTheDayService.schedule(day, request.mapDifficultyId()));
    }
}
