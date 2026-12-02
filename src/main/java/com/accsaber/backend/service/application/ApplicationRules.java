package com.accsaber.backend.service.application;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.repository.application.ApplicationGrantRepository;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.chat.ChatRelayRepository;
import com.accsaber.backend.repository.webhook.WebhookSubscriptionRepository;
import com.accsaber.backend.service.webhook.WebhookSubscriptions;

import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
class ApplicationRules {

    static final int MAX_ACTIVE_PER_OWNER = 5;

    private final ApplicationRepository applicationRepository;
    private final ApplicationGrantRepository grantRepository;
    private final WebhookSubscriptionRepository webhookRepository;
    private final ChatRelayRepository chatRelayRepository;
    private final WebhookSubscriptions webhooks;
    private final ApplicationRevocations revocations;

    void requireRoom(Long ownerId) {
        if (applicationRepository.countByOwner_IdAndActiveTrue(ownerId) >= MAX_ACTIVE_PER_OWNER) {
            throw new ConflictException("You can have at most " + MAX_ACTIVE_PER_OWNER + " active applications");
        }
    }

    void requireFreeName(String name, UUID self) {
        applicationRepository.findActiveIdByName(name)
                .filter(existing -> !existing.equals(self))
                .ifPresent(existing -> {
                    throw new ValidationException("name", "An application with this name already exists");
                });
    }

    void turnOn(Application application) {
        if (application.isActive()) {
            return;
        }
        requireRoom(application.getOwner().getId());
        requireFreeName(application.getName(), application.getId());
        application.setActive(true);
    }

    void turnOff(Application application) {
        if (!application.isActive()) {
            return;
        }
        UUID id = application.getId();
        grantRepository.deleteByApplication(id);
        webhookRepository.deleteByApplication(id);
        chatRelayRepository.deleteByApplication(id);
        webhooks.invalidate();
        revocations.revokeApplication(id);
        application.setActive(false);
    }
}
