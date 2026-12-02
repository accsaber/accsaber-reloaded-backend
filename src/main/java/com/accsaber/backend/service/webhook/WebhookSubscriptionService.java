package com.accsaber.backend.service.webhook;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.UnauthorizedException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.webhook.WebhookRequest;
import com.accsaber.backend.model.dto.response.webhook.WebhookDeliveryResponse;
import com.accsaber.backend.model.dto.response.webhook.WebhookKeyResponse;
import com.accsaber.backend.model.dto.response.webhook.WebhookResponse;
import com.accsaber.backend.model.entity.application.ApplicationGrantId;
import com.accsaber.backend.model.entity.application.ApplicationScope;
import com.accsaber.backend.model.entity.webhook.WebhookEvent;
import com.accsaber.backend.model.entity.webhook.WebhookFormat;
import com.accsaber.backend.model.entity.webhook.WebhookSubscription;
import com.accsaber.backend.model.entity.webhook.WebhookTargetType;
import com.accsaber.backend.repository.application.ApplicationGrantRepository;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.webhook.WebhookDeliveryRepository;
import com.accsaber.backend.repository.webhook.WebhookSubscriptionRepository;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.util.Texts;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class WebhookSubscriptionService {

    static final int MAX_PER_APPLICATION = 200;

    private static final int DELIVERY_LOG_SIZE = 50;

    private final WebhookSubscriptionRepository subscriptionRepository;
    private final WebhookDeliveryRepository deliveryRepository;
    private final ApplicationRepository applicationRepository;
    private final ApplicationGrantRepository grantRepository;
    private final WebhookSubscriptions subscriptions;
    private final WebhookSender sender;
    private final WebhookMapper mapper;

    public WebhookKeyResponse signingKey() {
        return sender.signingKey();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public WebhookResponse create(Object principal, UUID applicationId, WebhookRequest request) {
        requireManaged(applicationId, principal);
        WebhookSubscription draft = draft(applicationId, request);
        if (subscriptionRepository.countByApplicationId(applicationId) >= MAX_PER_APPLICATION) {
            throw new ConflictException("An application can have at most " + MAX_PER_APPLICATION + " webhooks");
        }
        if (!sender.ping(draft.getUrl(), draft.getFormat())) {
            throw new ValidationException("url", "The URL did not answer the ping with a 2xx status");
        }
        WebhookSubscription saved = subscriptionRepository.save(draft);
        subscriptions.invalidate();
        return mapper.toResponses(List.of(saved)).getFirst();
    }

    @Transactional(readOnly = true)
    public List<WebhookResponse> list(Object principal, UUID applicationId) {
        requireManaged(applicationId, principal);
        return mapper.toResponses(subscriptionRepository.findByApplicationIdOrderByCreatedAtDesc(applicationId));
    }

    @Transactional
    public WebhookResponse setActive(Object principal, UUID applicationId, UUID webhookId, boolean active) {
        requireManaged(applicationId, principal);
        WebhookSubscription subscription = subscriptionRepository.requireOf(webhookId, applicationId);
        subscription.setActive(active);
        subscription.setFailureStreak(0);
        subscriptions.invalidate();
        return mapper.toResponses(List.of(subscription)).getFirst();
    }

    @Transactional(readOnly = true)
    public List<WebhookResponse> listForStaff(UUID applicationId) {
        applicationRepository.require(applicationId);
        return mapper.toResponses(subscriptionRepository.findByApplicationIdOrderByCreatedAtDesc(applicationId));
    }

    @Transactional
    public void delete(Object principal, UUID applicationId, UUID webhookId) {
        requireManaged(applicationId, principal);
        deleteForStaff(applicationId, webhookId);
    }

    @Transactional
    public void deleteForStaff(UUID applicationId, UUID webhookId) {
        subscriptionRepository.delete(subscriptionRepository.requireOf(webhookId, applicationId));
        subscriptions.invalidate();
    }

    @Transactional(readOnly = true)
    public List<WebhookDeliveryResponse> deliveries(Object principal, UUID applicationId, UUID webhookId) {
        requireManaged(applicationId, principal);
        return deliveriesForStaff(applicationId, webhookId);
    }

    @Transactional(readOnly = true)
    public List<WebhookDeliveryResponse> deliveriesForStaff(UUID applicationId, UUID webhookId) {
        subscriptionRepository.requireOf(webhookId, applicationId);
        return deliveryRepository
                .findBySubscriptionIdOrderByCreatedAtDesc(webhookId, PageRequest.ofSize(DELIVERY_LOG_SIZE)).stream()
                .map(mapper::toResponse)
                .toList();
    }

    private void requireManaged(UUID applicationId, Object principal) {
        if (principal instanceof UUID self) {
            if (!self.equals(applicationId)) {
                throw new ForbiddenException("An application can only manage its own webhooks");
            }
            return;
        }
        if (!(principal instanceof PlayerUserDetails player)) {
            throw new UnauthorizedException("Player authentication required");
        }
        if (!applicationRepository.requireOwned(applicationId, player.getUserId()).isActive()) {
            throw new ConflictException("This application is turned off");
        }
    }

    private WebhookSubscription draft(UUID applicationId, WebhookRequest request) {
        String rejection = sender.rejection(request.url());
        if (rejection != null) {
            throw new ValidationException("url", rejection);
        }
        String targetId = Texts.trimToNull(request.targetId());
        requireValidTarget(request.events(), request.targetType(), targetId);
        return WebhookSubscription.builder()
                .applicationId(applicationId)
                .userId(consentingPlayer(applicationId, request, targetId))
                .url(request.url())
                .format(request.format() == null ? WebhookFormat.json : request.format())
                .events(EnumSet.copyOf(request.events()))
                .targetType(request.targetType())
                .targetId(targetId)
                .build();
    }

    private static void requireValidTarget(Set<WebhookEvent> events, WebhookTargetType type, String targetId) {
        if ((type == null) != (targetId == null)) {
            throw new ValidationException("targetId", "targetType and targetId go together");
        }
        if (type == WebhookTargetType.player && !targetId.chars().allMatch(Character::isDigit)) {
            throw new ValidationException("targetId", "A player target is a user id");
        }
        if (type != null && type != WebhookTargetType.player && !isUuid(targetId)) {
            throw new ValidationException("targetId", "A " + type + " target is a UUID");
        }
        events.stream().filter(event -> !event.allows(type)).findFirst().ifPresent(event -> {
            throw new ValidationException("events", type == null
                    ? event.wire() + " needs a target"
                    : event.wire() + " cannot target a " + type);
        });
    }

    private static boolean isUuid(String value) {
        try {
            UUID.fromString(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private Long consentingPlayer(UUID applicationId, WebhookRequest request, String targetId) {
        Map<Boolean, Set<ApplicationScope>> scopes = request.events().stream()
                .map(WebhookEvent::consent)
                .filter(Objects::nonNull)
                .collect(Collectors.partitioningBy(ApplicationScope::applicationOnly, Collectors.toSet()));
        requireOwnScopes(applicationId, scopes.get(true));
        Set<ApplicationScope> needed = scopes.get(false);
        if (needed.isEmpty()) {
            return null;
        }
        Long userId = request.userId();
        if (userId == null) {
            throw new ValidationException("userId", "These events need the player who authorized the application");
        }
        if (request.events().contains(WebhookEvent.NOTIFICATION_CREATED) && !userId.toString().equals(targetId)) {
            throw new ValidationException("targetId", "Notifications can only target the player who authorized");
        }
        grantRepository.findById(new ApplicationGrantId(applicationId, userId))
                .filter(grant -> grant.getScopes().containsAll(needed))
                .orElseThrow(() -> new ForbiddenException(
                        "The player has not granted this application " + ApplicationScope.join(needed)));
        return userId;
    }

    private void requireOwnScopes(UUID applicationId, Set<ApplicationScope> needed) {
        if (!needed.isEmpty() && !applicationRepository.findById(applicationId)
                .filter(application -> application.getScopes().containsAll(needed))
                .isPresent()) {
            throw new ForbiddenException("This application does not hold " + ApplicationScope.join(needed));
        }
    }

}
