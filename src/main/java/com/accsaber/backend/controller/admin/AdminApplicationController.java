package com.accsaber.backend.controller.admin;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.application.ApplicationScopesRequest;
import com.accsaber.backend.model.dto.response.application.AdminApplicationResponse;
import com.accsaber.backend.model.dto.response.application.ApplicationResponse;
import com.accsaber.backend.model.dto.response.application.AuthorizedPlayerResponse;
import com.accsaber.backend.model.dto.response.webhook.WebhookDeliveryResponse;
import com.accsaber.backend.model.dto.response.webhook.WebhookResponse;
import com.accsaber.backend.security.StaffUserDetails;
import com.accsaber.backend.service.application.ApplicationAdminService;
import com.accsaber.backend.service.webhook.WebhookSubscriptionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/admin/applications")
@RequiredArgsConstructor
@Tag(name = "Admin - Operations")
@PreAuthorize("hasRole('ADMIN')")
public class AdminApplicationController {

    private final ApplicationAdminService applicationService;
    private final WebhookSubscriptionService webhookService;

    @Operation(summary = "Every application", description = "Search by application or owner name. Sort by name, "
            + "createdAt or owner.name.")
    @GetMapping
    public ResponseEntity<Page<AdminApplicationResponse>> list(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean active,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(applicationService.findAll(search, active, pageable));
    }

    @Operation(summary = "One application", description = "Inactive ones too.")
    @GetMapping("/{id}")
    public ResponseEntity<AdminApplicationResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(applicationService.find(id));
    }

    @Operation(summary = "Set an application's own scopes", description = "Replaces the whole set. Only takes scopes "
            + "a player can't grant, for client_credentials.")
    @PutMapping("/{id}/scopes")
    public ResponseEntity<ApplicationResponse> setScopes(
            @PathVariable UUID id,
            @Valid @RequestBody ApplicationScopesRequest request) {
        return ResponseEntity.ok(applicationService.setScopes(id, request.scopes()));
    }

    @Operation(summary = "Turn an application off or on", description = "Off suspends it. The owner can't turn it "
            + "back on.")
    @PatchMapping("/{id}/active")
    public ResponseEntity<AdminApplicationResponse> setActive(
            @PathVariable UUID id,
            @RequestParam boolean active,
            @RequestParam(required = false) String reason,
            @AuthenticationPrincipal StaffUserDetails staff) {
        return ResponseEntity.ok(
                applicationService.setActive(id, active, reason, staff.getStaffUser().getId()));
    }

    @Operation(summary = "An application's webhooks")
    @GetMapping("/{id}/webhooks")
    public ResponseEntity<List<WebhookResponse>> webhooks(@PathVariable UUID id) {
        return ResponseEntity.ok(webhookService.listForStaff(id));
    }

    @Operation(summary = "A webhook's last deliveries")
    @GetMapping("/{id}/webhooks/{webhookId}/deliveries")
    public ResponseEntity<List<WebhookDeliveryResponse>> deliveries(
            @PathVariable UUID id,
            @PathVariable UUID webhookId) {
        return ResponseEntity.ok(webhookService.deliveriesForStaff(id, webhookId));
    }

    @Operation(summary = "Remove a webhook")
    @DeleteMapping("/{id}/webhooks/{webhookId}")
    public ResponseEntity<Void> deleteWebhook(@PathVariable UUID id, @PathVariable UUID webhookId) {
        webhookService.deleteForStaff(id, webhookId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Players who approved an application")
    @GetMapping("/{id}/authorizations")
    public ResponseEntity<Page<AuthorizedPlayerResponse>> players(
            @PathVariable UUID id,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(applicationService.findPlayers(id, pageable));
    }
}
