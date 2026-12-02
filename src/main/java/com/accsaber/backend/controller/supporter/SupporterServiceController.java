package com.accsaber.backend.controller.supporter;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.supporter.AssignSupporterEventRequest;
import com.accsaber.backend.model.dto.request.supporter.ClaimByRoleSignalRequest;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.entity.supporter.KofiEvent;
import com.accsaber.backend.security.RequiresScope;
import com.accsaber.backend.service.supporter.SupporterService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/supporters")
@RequiredArgsConstructor
@Tag(name = "Admin - Players")
@PreAuthorize("hasRole('APPLICATION')")
public class SupporterServiceController {

    private final SupporterService supporterService;

    @Operation(summary = "Ko-fi role assigned signal")
    @RequiresScope(ApplicationScope.SUPPORTERS_MANAGE)
    @PostMapping("/claim-by-role")
    public ResponseEntity<Map<String, Object>> claimByRole(@Valid @RequestBody ClaimByRoleSignalRequest request) {
        Instant when = request.assignedAt() != null ? request.assignedAt() : Instant.now();
        Optional<KofiEvent> claimed = supporterService.claimByRoleSignalForDiscord(
                request.discordId(), request.tierName(), when);
        return ResponseEntity.ok(Map.of(
                "matched", claimed.isPresent(),
                "kofiTransactionId", claimed.map(KofiEvent::getKofiTransactionId).orElse("")));
    }

    @Operation(summary = "Claim a Ko-fi event by hand")
    @RequiresScope(ApplicationScope.SUPPORTERS_MANAGE)
    @PostMapping("/assign")
    public ResponseEntity<Void> assign(@Valid @RequestBody AssignSupporterEventRequest request) {
        supporterService.claimByAdminForDiscord(request.kofiTransactionId(), request.discordId());
        return ResponseEntity.noContent().build();
    }
}
