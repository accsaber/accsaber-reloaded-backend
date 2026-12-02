package com.accsaber.backend.controller.application;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.accsaber.backend.model.dto.request.application.AuthorizationRequest;
import com.accsaber.backend.model.dto.request.application.TokenRequest;
import com.accsaber.backend.model.dto.response.application.AuthorizedApplicationResponse;
import com.accsaber.backend.model.dto.response.application.TokenResponse;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.application.ApplicationAuthorizationService;
import com.accsaber.backend.service.application.ApplicationTokenService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/v1/oauth")
@RequiredArgsConstructor
@Tag(name = "Applications")
public class ApplicationAuthorizationController {

    private final ApplicationAuthorizationService authorizationService;
    private final ApplicationTokenService tokenService;

    @Operation(summary = "Approve an application", description = "Called by the consent page. The code "
            + "lasts 5 minutes and works once.")
    @PostMapping("/authorizations")
    public ResponseEntity<Map<String, String>> authorize(
            @Valid @RequestBody AuthorizationRequest request,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        Long me = PlayerUserDetails.require(principal).getUserId();
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(Map.of("code", authorizationService.authorize(me, request)));
    }

    @Operation(summary = "Applications you approved")
    @GetMapping("/authorizations")
    public ResponseEntity<List<AuthorizedApplicationResponse>> authorized(
            @AuthenticationPrincipal PlayerUserDetails principal) {
        return ResponseEntity.ok(
                authorizationService.findAuthorized(PlayerUserDetails.require(principal).getUserId()));
    }

    @Operation(summary = "Remove an application's access")
    @DeleteMapping("/authorizations/{applicationId}")
    public ResponseEntity<Void> revoke(
            @PathVariable UUID applicationId,
            @AuthenticationPrincipal PlayerUserDetails principal) {
        authorizationService.revoke(PlayerUserDetails.require(principal).getUserId(), applicationId);
        return ResponseEntity.noContent().build();
    }

    @Operation(summary = "Exchange a code or refresh token", description = "grant_type is authorization_code "
            + "or refresh_token. Client credentials go in the form or in HTTP Basic.")
    @PostMapping(value = "/token", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<TokenResponse> token(
            @Valid @ModelAttribute TokenRequest request,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(tokenService.exchange(request, authorization));
    }
}
