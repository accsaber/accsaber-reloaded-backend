package com.accsaber.backend.controller.application;

import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.webhook.WebhookRequest;
import com.accsaber.backend.model.dto.response.webhook.WebhookDeliveryResponse;
import com.accsaber.backend.model.dto.response.webhook.WebhookKeyResponse;
import com.accsaber.backend.model.dto.response.webhook.WebhookResponse;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.security.RequiresScope;
import com.accsaber.backend.service.webhook.WebhookSubscriptionService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/applications")
@RequiredArgsConstructor
@Tag(name = "Applications")
public class WebhookController {

    private final WebhookSubscriptionService webhookService;

    @Operation(summary = "Webhook signing key", description = "Ed25519 public key, hex. Each delivery signs "
            + "`timestamp.url.body` in X-AccSaber-Signature, where url is the webhook's URL as registered.")
    @GetMapping("/webhook-key")
    public ResponseEntity<WebhookKeyResponse> signingKey() {
        return ResponseEntity.ok(webhookService.signingKey());
    }

    @Operation(summary = "Add a webhook", description = "The URL gets a ping and has to answer 2xx. You can mix "
            + "targets, and none means site-wide. The owner or the application's own token can call this.")
    @RequiresScope(ApplicationScope.WEBHOOKS_MANAGE)
    @PostMapping("/{id}/webhooks")
    public ResponseEntity<WebhookResponse> create(
            @PathVariable UUID id,
            @Valid @RequestBody WebhookRequest request,
            @AuthenticationPrincipal Object principal) {
        return ResponseEntity.status(HttpStatus.CREATED).body(webhookService.create(principal, id, request));
    }

    @Operation(summary = "An application's webhooks")
    @RequiresScope(ApplicationScope.WEBHOOKS_MANAGE)
    @GetMapping("/{id}/webhooks")
    public ResponseEntity<List<WebhookResponse>> list(@PathVariable UUID id,
            @AuthenticationPrincipal Object principal) {
        return ResponseEntity.ok(webhookService.list(principal, id));
    }

    @Operation(summary = "Edit a webhook", description = "Send the whole webhook again with your changes, anything "
            + "you leave out gets cleared. A new URL or format gets a ping first.")
    @RequiresScope(ApplicationScope.WEBHOOKS_MANAGE)
    @PutMapping("/{id}/webhooks/{webhookId}")
    public ResponseEntity<WebhookResponse> update(
            @PathVariable UUID id,
            @PathVariable UUID webhookId,
            @Valid @RequestBody WebhookRequest request,
            @AuthenticationPrincipal Object principal) {
        return ResponseEntity.ok(webhookService.update(principal, id, webhookId, request));
    }

    @Operation(summary = "Turn a webhook on or off", description = "Turning it on clears the failure streak.")
    @RequiresScope(ApplicationScope.WEBHOOKS_MANAGE)
    @PatchMapping("/{id}/webhooks/{webhookId}/active")
    public ResponseEntity<WebhookResponse> setActive(
            @PathVariable UUID id,
            @PathVariable UUID webhookId,
            @RequestParam boolean active,
            @AuthenticationPrincipal Object principal) {
        return ResponseEntity.ok(webhookService.setActive(principal, id, webhookId, active));
    }

    @Operation(summary = "Remove a webhook")
    @RequiresScope(ApplicationScope.WEBHOOKS_MANAGE)
    @DeleteMapping("/{id}/webhooks/{webhookId}")
    public ResponseEntity<Void> delete(
            @PathVariable UUID id,
            @PathVariable UUID webhookId,
            @AuthenticationPrincipal Object principal) {
        webhookService.delete(principal, id, webhookId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "A webhook's last 50 deliveries")
    @RequiresScope(ApplicationScope.WEBHOOKS_MANAGE)
    @GetMapping("/{id}/webhooks/{webhookId}/deliveries")
    public ResponseEntity<List<WebhookDeliveryResponse>> deliveries(
            @PathVariable UUID id,
            @PathVariable UUID webhookId,
            @AuthenticationPrincipal Object principal) {
        return ResponseEntity.ok(webhookService.deliveries(principal, id, webhookId));
    }
}
