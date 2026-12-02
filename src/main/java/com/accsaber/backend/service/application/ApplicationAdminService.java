package com.accsaber.backend.service.application;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.response.application.AdminApplicationResponse;
import com.accsaber.backend.model.dto.response.application.ApplicationResponse;
import com.accsaber.backend.model.dto.response.application.AuthorizedPlayerResponse;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.repository.application.ApplicationGrantRepository;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.webhook.WebhookSubscriptionRepository;
import com.accsaber.backend.util.Texts;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class ApplicationAdminService {

    private final ApplicationRepository applicationRepository;
    private final ApplicationGrantRepository grantRepository;
    private final WebhookSubscriptionRepository webhookRepository;
    private final ApplicationRules rules;
    private final ApplicationRevocations revocations;
    private final ApplicationMapper mapper;

    @Transactional(readOnly = true)
    public Page<AdminApplicationResponse> findAll(String search, Boolean active, Pageable pageable) {
        return applicationRepository.findAdminRows(Texts.trimToNull(search), active, pageable)
                .map(row -> new AdminApplicationResponse(mapper.toResponse(row.getApplication()),
                        row.getAuthorizedPlayers(), row.getWebhooks()));
    }

    @Transactional(readOnly = true)
    public AdminApplicationResponse find(UUID id) {
        return withCounts(applicationRepository.require(id));
    }

    @Transactional(readOnly = true)
    public Page<AuthorizedPlayerResponse> findPlayers(UUID id, Pageable pageable) {
        applicationRepository.require(id);
        return grantRepository.findPlayers(id, pageable).map(mapper::toAuthorizedPlayer);
    }

    @Transactional
    public ApplicationResponse setScopes(UUID id, Set<ApplicationScope> scopes) {
        if (!scopes.stream().allMatch(ApplicationScope::applicationOnly)) {
            throw new ValidationException("scopes", "Only scopes a player cannot grant go on an application");
        }
        Application application = applicationRepository.requireActive(id);
        application.setScopes(scopes);
        revocations.revokeApplication(id);
        return mapper.toResponse(application);
    }

    @Transactional
    public AdminApplicationResponse setActive(UUID id, boolean active, String reason, UUID staffId) {
        Application application = applicationRepository.require(id);
        if (active) {
            rules.turnOn(application);
        } else {
            rules.turnOff(application);
        }
        application.setSuspendedAt(active ? null : Instant.now());
        application.setSuspensionReason(active ? null : Texts.trimToNull(reason));
        log.info("Staff {} turned application {} {}", staffId, id, active ? "on" : "off");
        return withCounts(application);
    }

    private AdminApplicationResponse withCounts(Application application) {
        return new AdminApplicationResponse(mapper.toResponse(application),
                grantRepository.countByApplication_Id(application.getId()),
                webhookRepository.countByApplicationId(application.getId()));
    }
}
