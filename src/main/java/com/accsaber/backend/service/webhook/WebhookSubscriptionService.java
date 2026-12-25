package com.accsaber.backend.service.webhook;

import java.util.EnumSet;
import java.util.HashSet;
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
import org.springframework.transaction.support.TransactionTemplate;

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
import com.accsaber.backend.model.entity.webhook.WebhookTarget;
import com.accsaber.backend.model.entity.webhook.WebhookTargetType;
import com.accsaber.backend.repository.application.ApplicationGrantRepository;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.webhook.WebhookDeliveryRepository;
import com.accsaber.backend.repository.webhook.WebhookSubscriptionRepository;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.util.Slugs;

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
    private final TransactionTemplate transactionTemplate;

    public WebhookKeyResponse signingKey() {
        return sender.signingKey();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public WebhookResponse create(Object principal, UUID applicationId, WebhookRequest request) {
        requireManaged(applicationId, principal);
        WebhookSubscription draft = draft(applicationId, request);
        requireRoom(applicationId, draft.slots());
        requirePing(draft);
        WebhookSubscription saved = subscriptionRepository.save(draft);
        subscriptions.invalidate();
        return mapper.toResponses(List.of(saved)).getFirst();
    }

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public WebhookResponse update(Object principal, UUID applicationId, UUID webhookId, WebhookRequest request) {
        requireManaged(applicationId, principal);
        WebhookSubscription current = subscriptionRepository.requireOf(webhookId, applicationId);
        WebhookSubscription draft = draft(applicationId, request);
        requireRoom(applicationId, draft.slots() - current.slots());
        boolean pinged = !draft.getUrl().equals(current.getUrl()) || draft.getFormat() != current.getFormat();
        if (pinged) {
            requirePing(draft);
        }
        return transactionTemplate.execute(status -> {
            WebhookSubscription subscription = subscriptionRepository.requireForUpdate(webhookId, applicationId);
            apply(draft, subscription);
            if (pinged) {
                subscription.setFailureStreak(0);
            }
            subscriptions.invalidate();
            return mapper.toResponses(List.of(subscription)).getFirst();
        });
    }

    @Transactional(readOnly = true)
    public List<WebhookResponse> list(Object principal, UUID applicationId) {
        requireManaged(applicationId, principal);
        return mapper.toResponses(subscriptionRepository.findByApplicationIdOrderByCreatedAtDesc(applicationId));
    }

    @Transactional
    public WebhookResponse setActive(Object principal, UUID applicationId, UUID webhookId, boolean active) {
        requireManaged(applicationId, principal);
        WebhookSubscription subscription = subscriptionRepository.requireForUpdate(webhookId, applicationId);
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

    private void requireRoom(UUID applicationId, int added) {
        if (subscriptionRepository.countSlots(applicationId) + added > MAX_PER_APPLICATION) {
            throw new ConflictException("An application can have at most " + MAX_PER_APPLICATION
                    + " targets across all its webhooks");
        }
    }

    private void requirePing(WebhookSubscription draft) {
        if (!sender.ping(draft.getUrl(), draft.getFormat())) {
            throw new ValidationException("url", "The URL did not answer the ping with a 2xx status");
        }
    }

    private static void apply(WebhookSubscription draft, WebhookSubscription subscription) {
        subscription.setUserId(draft.getUserId());
        subscription.setUrl(draft.getUrl());
        subscription.setFormat(draft.getFormat());
        subscription.setEvents(draft.getEvents());
        subscription.getTargets().clear();
        subscription.getTargets().addAll(draft.getTargets());
    }

    private WebhookSubscription draft(UUID applicationId, WebhookRequest request) {
        String rejection = sender.rejection(request.url());
        if (rejection != null) {
            throw new ValidationException("url", rejection);
        }
        requireValidTargets(request.events(), request.targets());
        return WebhookSubscription.builder()
                .applicationId(applicationId)
                .userId(consentingPlayer(applicationId, request))
                .url(request.url())
                .format(request.format() == null ? WebhookFormat.json : request.format())
                .events(EnumSet.copyOf(request.events()))
                .targets(new HashSet<>(request.targets()))
                .build();
    }

    private static void requireValidTargets(Set<WebhookEvent> events, Set<WebhookTarget> targets) {
        for (WebhookTarget target : targets) {
            requireValidId(target);
            if (events.stream().noneMatch(event -> event.allows(target.type()))) {
                throw new ValidationException("targets", "None of these events work with a " + target.type());
            }
        }
        for (WebhookEvent event : events) {
            if (targets.isEmpty() ? !event.allows(null)
                    : targets.stream().noneMatch(target -> event.allows(target.type()))) {
                throw new ValidationException("events", event.wire() + " needs a target it works with");
            }
        }
    }

    private static void requireValidId(WebhookTarget target) {
        if (target.type() == WebhookTargetType.player) {
            if (!target.id().matches("\\d{1,18}")) {
                throw new ValidationException("targets", "A player target is a user id");
            }
        } else if (!target.id().equals(String.valueOf(Slugs.uuidOrNull(target.id())))) {
            throw new ValidationException("targets", "A " + target.type() + " target is a lowercase UUID");
        }
    }

    private Long consentingPlayer(UUID applicationId, WebhookRequest request) {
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
        if (request.events().contains(WebhookEvent.NOTIFICATION_CREATED) && request.targets().stream()
                .anyMatch(target -> target.type() == WebhookTargetType.player
                        && !target.id().equals(userId.toString()))) {
            throw new ValidationException("targets", "Notifications can only target the player who authorized");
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
