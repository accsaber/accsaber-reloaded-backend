package com.accsaber.backend.controller.application;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import com.accsaber.backend.model.dto.request.OnCreate;
import com.accsaber.backend.model.dto.request.application.ApplicationRequest;
import com.accsaber.backend.model.dto.response.application.ApplicationCredentialsResponse;
import com.accsaber.backend.model.dto.response.application.ApplicationResponse;
import com.accsaber.backend.model.dto.response.application.AuthorizedPlayerResponse;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.application.ApplicationIconService;
import com.accsaber.backend.service.application.ApplicationService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/applications")
@RequiredArgsConstructor
@Tag(name = "Applications")
public class ApplicationController {

    private final ApplicationService applicationService;
    private final ApplicationIconService iconService;

    @Operation(summary = "Register an application", description = "Up to 5 active per player. Pass "
            + "confidential=true to get a secret, shown only in this response.")
    @PostMapping
    public ResponseEntity<ApplicationCredentialsResponse> create(
            @Validated(OnCreate.class) @RequestBody ApplicationRequest request,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(applicationService.create(PlayerUserDetails.require(principal).getUserId(), request));
    }

    @Operation(summary = "Your applications", description = "Inactive ones included.")
    @GetMapping("/me")
    public ResponseEntity<List<ApplicationResponse>> mine(@AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(applicationService.findOwned(PlayerUserDetails.require(principal).getUserId()));
    }

    @Operation(summary = "One application")
    @GetMapping("/{id}")
    public ResponseEntity<ApplicationResponse> get(@PathVariable UUID id) {
        return ResponseEntity.ok(applicationService.findActive(id));
    }

    @Operation(summary = "Upload the application icon", description = "A square image. Use the returned URL. "
            + "It changes on every upload.")
    @PostMapping(value = "/{id}/icon", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ApplicationResponse> uploadIcon(
            @PathVariable UUID id,
            @RequestPart("file") MultipartFile file,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(
                iconService.upload(PlayerUserDetails.require(principal).getUserId(), id, file));
    }

    @Operation(summary = "Remove the application icon")
    @DeleteMapping("/{id}/icon")
    public ResponseEntity<ApplicationResponse> removeIcon(
            @PathVariable UUID id,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(iconService.remove(PlayerUserDetails.require(principal).getUserId(), id));
    }

    @Operation(summary = "Players who approved your application")
    @GetMapping("/{id}/authorizations")
    public ResponseEntity<Page<AuthorizedPlayerResponse>> players(
            @PathVariable UUID id,
            @PageableDefault(size = 20, sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(
                applicationService.findPlayers(PlayerUserDetails.require(principal).getUserId(), id, pageable));
    }

    @Operation(summary = "Edit an application", description = "Send only what changes.")
    @PatchMapping("/{id}")
    public ResponseEntity<ApplicationResponse> update(
            @PathVariable UUID id,
            @Valid @RequestBody ApplicationRequest request,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(
                applicationService.update(PlayerUserDetails.require(principal).getUserId(), id, request));
    }

    @Operation(summary = "New secret", description = "The old secret stops working. A public application "
            + "becomes confidential.")
    @PostMapping("/{id}/secret")
    public ResponseEntity<ApplicationCredentialsResponse> rotateSecret(
            @PathVariable UUID id,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(
                applicationService.rotateSecret(PlayerUserDetails.require(principal).getUserId(), id));
    }

    @Operation(summary = "Turn an application on or off", description = "Turning it off signs every player "
            + "out of it.")
    @PatchMapping("/{id}/active")
    public ResponseEntity<ApplicationResponse> setActive(
            @PathVariable UUID id,
            @RequestParam boolean active,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(
                applicationService.setActive(PlayerUserDetails.require(principal).getUserId(), id, active));
    }
}
