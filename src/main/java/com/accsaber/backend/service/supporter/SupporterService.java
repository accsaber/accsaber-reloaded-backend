package com.accsaber.backend.service.supporter;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.UnauthorizedException;
import com.accsaber.backend.model.dto.request.supporter.ManualSupporterGrantRequest;
import com.accsaber.backend.model.dto.response.supporter.ManualSupporterGrantResponse;
import com.accsaber.backend.model.dto.response.supporter.SupporterCreditsRowResponse;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.supporter.KofiClaimSource;
import com.accsaber.backend.model.entity.supporter.KofiEvent;
import com.accsaber.backend.model.entity.supporter.KofiEventType;
import com.accsaber.backend.model.entity.supporter.SupporterAccount;
import com.accsaber.backend.model.entity.supporter.SupporterTier;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.item.ItemRepository;
import com.accsaber.backend.repository.supporter.KofiEventRepository;
import com.accsaber.backend.repository.supporter.SupporterAccountRepository;
import com.accsaber.backend.repository.supporter.SupporterTierRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.clan.ClanRefCache;
import com.accsaber.backend.service.item.ItemAwardService;
import com.accsaber.backend.util.Rounding;
import com.accsaber.backend.util.Texts;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class SupporterService {

    private static final Duration BILLING_CYCLE = Duration.ofDays(30);
    private static final Duration RENEWAL_GRACE = Duration.ofDays(5);
    private static final Duration ROLE_CORRELATION_WINDOW = Duration.ofMinutes(30);

    private final KofiEventRepository kofiEventRepository;
    private final SupporterAccountRepository supporterAccountRepository;
    private final SupporterTierRepository supporterTierRepository;
    private final UserRepository userRepository;
    private final ItemRepository itemRepository;
    private final ItemAwardService itemAwardService;
    private final com.accsaber.backend.repository.user.OauthConnectionRepository oauthConnectionRepository;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Value("${accsaber.kofi.verification-token:}")
    private String kofiVerificationToken;

    @Transactional
    public Optional<KofiEvent> receiveWebhook(String data) {
        if (kofiVerificationToken == null || kofiVerificationToken.isBlank()) {
            log.error("Ko-fi webhook received but accsaber.kofi.verification-token is not configured");
            throw new UnauthorizedException("Webhook verification not configured");
        }

        JsonNode payload;
        try {
            payload = objectMapper.readTree(data);
        } catch (Exception e) {
            log.warn("Ko-fi webhook payload not valid JSON: {}", e.getMessage());
            return Optional.empty();
        }

        String suppliedToken = textOrNull(payload, "verification_token");
        if (suppliedToken == null || !MessageDigest.isEqual(
                kofiVerificationToken.getBytes(StandardCharsets.UTF_8),
                suppliedToken.getBytes(StandardCharsets.UTF_8))) {
            throw new UnauthorizedException("Invalid Ko-fi verification token");
        }
        return Optional.of(recordEvent(payload));
    }

    private KofiEvent recordEvent(JsonNode payload) {
        String txnId = textOrNull(payload, "kofi_transaction_id");
        if (txnId == null || txnId.isBlank()) {
            throw new IllegalArgumentException("kofi_transaction_id missing");
        }

        Optional<KofiEvent> existing = kofiEventRepository.findByKofiTransactionId(txnId);
        if (existing.isPresent()) {
            log.info("Ko-fi event {} already recorded, ignoring duplicate", txnId);
            return existing.get();
        }

        KofiEvent event = KofiEvent.builder()
                .kofiTransactionId(txnId)
                .type(KofiEventType.fromKofiPayload(textOrNull(payload, "type")))
                .email(textOrNull(payload, "email"))
                .fromName(textOrNull(payload, "from_name"))
                .amountCents(parseAmountCents(textOrNull(payload, "amount")))
                .currency(textOrDefault(payload, "currency", "USD"))
                .tierName(textOrNull(payload, "tier_name"))
                .subscription(boolOrFalse(payload, "is_subscription_payment"))
                .firstSubscription(boolOrFalse(payload, "is_first_subscription_payment"))
                .payload(payload)
                .build();
        KofiEvent saved = kofiEventRepository.save(event);
        tryAutoClaimByEmail(saved);
        return saved;
    }

    private void tryAutoClaimByEmail(KofiEvent event) {
        if (event.getEmail() == null || event.getEmail().isBlank())
            return;
        List<Long> prior = kofiEventRepository.findClaimedUserIdsByEmail(
                event.getEmail(), org.springframework.data.domain.PageRequest.of(0, 1));
        if (prior.isEmpty())
            return;
        try {
            claimEventForUser(event.getId(), prior.get(0), KofiClaimSource.webhook_email_match);
        } catch (Exception e) {
            log.warn("Auto-claim by email for event {} failed: {}", event.getKofiTransactionId(), e.getMessage());
        }
    }

    private void claimEventForUser(UUID eventId, Long userId, KofiClaimSource source) {
        KofiEvent event = kofiEventRepository.findById(eventId)
                .orElseThrow(() -> new ResourceNotFoundException("KofiEvent", eventId));
        if (event.getClaimedUser() != null) {
            throw new ConflictException("Ko-fi event already claimed", event.getKofiTransactionId());
        }
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));

        event.setClaimedUser(user);
        event.setClaimedAt(Instant.now());
        event.setClaimSource(source);
        kofiEventRepository.save(event);

        applyEntitlement(userId, event.getAmountCents(), event.getTierName());
        log.info("Ko-fi event {} claimed by user {} via {}", event.getKofiTransactionId(), userId, source);
    }

    private Optional<KofiEvent> claimByRoleSignal(Long userId, String tierName, Instant assignedAt) {
        SupporterTier signalTier = resolveTierByName(tierName).orElse(null);
        if (signalTier == null) {
            log.warn("Role-signal claim for user {}: tier name '{}' does not resolve to any supporter tier", userId,
                    tierName);
            return Optional.empty();
        }
        Instant since = assignedAt.minus(ROLE_CORRELATION_WINDOW);
        List<KofiEvent> candidates = kofiEventRepository.findUnclaimedSince(since);
        for (KofiEvent event : candidates) {
            SupporterTier eventTier = resolveTierByName(event.getTierName()).orElse(null);
            if (eventTier != null && eventTier.getTierKey().equals(signalTier.getTierKey())) {
                claimEventForUser(event.getId(), userId, KofiClaimSource.bot_role_event);
                return Optional.of(event);
            }
        }
        log.info("Role-signal claim for user {} tier {}: no unclaimed event in window", userId, tierName);
        return Optional.empty();
    }

    @Transactional
    public void claimByAdmin(String kofiTransactionId, Long userId) {
        KofiEvent event = kofiEventRepository.findByKofiTransactionId(kofiTransactionId)
                .orElseThrow(() -> new ResourceNotFoundException("KofiEvent", kofiTransactionId));
        claimEventForUser(event.getId(), userId, KofiClaimSource.admin_assign);
    }

    @Transactional
    public Optional<KofiEvent> claimByRoleSignalForDiscord(String discordId, String tierName, Instant assignedAt) {
        Long userId = resolveDiscordToUserId(discordId);
        return claimByRoleSignal(userId, tierName, assignedAt);
    }

    @Transactional
    public void claimByAdminForDiscord(String kofiTransactionId, String discordId) {
        Long userId = resolveDiscordToUserId(discordId);
        claimByAdmin(kofiTransactionId, userId);
    }

    @Transactional
    public ManualSupporterGrantResponse grantManually(ManualSupporterGrantRequest request) {
        Long userId = request.getUserId();
        int amountCents = request.getAmountCents();
        String tierName = request.getTierName();
        KofiEventType type = parseManualType(request.getType());
        String fromName = request.getFromName();
        String note = request.getNote();
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResourceNotFoundException("User", userId));
        if (resolveTierByName(tierName).isEmpty()) {
            throw new IllegalArgumentException("Unknown supporter tier: " + tierName);
        }

        Instant now = Instant.now();
        String txnId = "manual-" + UUID.randomUUID();

        com.fasterxml.jackson.databind.node.ObjectNode payload = objectMapper.createObjectNode();
        payload.put("manual", true);
        payload.put("grantedAt", now.toString());
        if (note != null && !note.isBlank())
            payload.put("note", note);
        if (fromName != null && !fromName.isBlank())
            payload.put("from_name", fromName);

        KofiEvent event = KofiEvent.builder()
                .kofiTransactionId(txnId)
                .type(type != null ? type : KofiEventType.donation)
                .email(request.getEmail())
                .fromName(fromName)
                .amountCents(amountCents)
                .currency("USD")
                .tierName(tierName)
                .subscription(type == KofiEventType.subscription)
                .firstSubscription(type == KofiEventType.subscription)
                .payload(payload)
                .claimedUser(user)
                .claimedAt(now)
                .claimSource(KofiClaimSource.admin_assign)
                .build();
        KofiEvent saved = kofiEventRepository.save(event);

        applyEntitlement(userId, amountCents, tierName);
        log.info("Manual supporter grant: user {} tier {} amount {}c (txn {})",
                userId, tierName, amountCents, txnId);
        return new ManualSupporterGrantResponse(saved.getKofiTransactionId(), String.valueOf(userId),
                saved.getTierName(), saved.getAmountCents(), saved.getType().name());
    }

    private static KofiEventType parseManualType(String raw) {
        if (raw == null || raw.isBlank()) return KofiEventType.donation;
        try {
            return KofiEventType.valueOf(raw.trim().toLowerCase());
        } catch (IllegalArgumentException e) {
            return KofiEventType.fromKofiPayload(raw);
        }
    }

    @Transactional(readOnly = true)
    public SupporterAccount findAccount(Long userId) {
        return supporterAccountRepository.findById(userId).orElse(null);
    }

    @Transactional(readOnly = true)
    public Optional<String> findCurrentTierKey(Long userId) {
        return supporterAccountRepository.findById(userId)
                .map(SupporterAccount::getCurrentTier)
                .map(SupporterTier::getTierKey);
    }

    @Transactional(readOnly = true)
    public boolean isActiveSupporter(Long userId) {
        return findCurrentTierKey(userId).isPresent();
    }

    @Transactional(readOnly = true)
    public java.util.Map<Long, String> findCurrentTiersByUserIds(java.util.Collection<Long> userIds) {
        if (userIds == null || userIds.isEmpty())
            return java.util.Map.of();
        java.util.Map<Long, String> result = new java.util.HashMap<>();
        for (SupporterAccount a : supporterAccountRepository.findActiveByUserIds(userIds)) {
            result.put(a.getUserId(), a.getCurrentTier().getTierKey());
        }
        return result;
    }

    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<SupporterCreditsRowResponse> findCredits(
            String status, org.springframework.data.domain.Pageable pageable) {
        String normalized = status == null ? "all" : status.toLowerCase();
        if (!normalized.equals("all") && !normalized.equals("active") && !normalized.equals("past")) {
            normalized = "all";
        }
        return supporterAccountRepository.findCredits(normalized, pageable)
                .map(SupporterService::toCreditsRow);
    }

    private static SupporterCreditsRowResponse toCreditsRow(SupporterAccount account) {
        SupporterCreditsRowResponse.SupporterCreditsRowResponseBuilder b = SupporterCreditsRowResponse.builder()
                .player(ClanRefCache.playerRef(account.getUser()))
                .lifetimeSupportedCents(account.getLifetimeSupportedCents())
                .tierStartedAt(account.getTierStartedAt())
                .firstSupportedAt(account.getCreatedAt());
        if (account.getCurrentTier() != null) {
            b.currentTier(account.getCurrentTier().getTierKey())
                    .currentTierDisplayName(account.getCurrentTier().getDisplayName());
        }
        return b.build();
    }

    @Transactional(readOnly = true)
    public org.springframework.data.domain.Page<KofiEvent> findEvents(
            String status, Long userId, String search,
            org.springframework.data.domain.Pageable pageable) {
        String normalized = status == null ? "all" : status.toLowerCase();
        if (!normalized.equals("all") && !normalized.equals("unclaimed") && !normalized.equals("claimed")) {
            normalized = "all";
        }
        String needle = Texts.trimToNull(search);
        return kofiEventRepository.findFiltered(normalized, userId, needle, pageable);
    }

    @Transactional(readOnly = true)
    public List<SupporterTier> findTiers() {
        return supporterTierRepository.findAllByOrderBySortOrderAsc();
    }

    private Long resolveDiscordToUserId(String discordId) {
        return oauthConnectionRepository.findByProviderAndProviderUserIdAndActiveTrue("discord", discordId)
                .map(c -> c.getUser().getId())
                .orElseThrow(() -> new ResourceNotFoundException("DiscordLink", discordId));
    }

    private void applyEntitlement(Long userId, int amountCents, String webhookTierName) {
        SupporterAccount account = loadOrCreateAccount(userId);
        account.setLifetimeSupportedCents(account.getLifetimeSupportedCents() + amountCents);

        SupporterTier explicitTier = resolveTierByName(webhookTierName).orElse(null);
        int remaining = amountCents + account.getBalanceCents();

        if (account.getCurrentTier() == null) {
            SupporterTier chosenTier = explicitTier != null
                    ? explicitTier
                    : highestAffordableTier(remaining).orElse(null);
            if (chosenTier == null) {
                account.setBalanceCents(remaining);
                supporterAccountRepository.save(account);
                return;
            }
            startTier(account, chosenTier, remaining);
        } else if (explicitTier != null && isHigherTier(explicitTier, account.getCurrentTier())) {
            int proratedRefund = prorateRemaining(account);
            remaining += proratedRefund;
            startTier(account, explicitTier, remaining);
        } else {
            account.setBalanceCents(remaining);
        }

        supporterAccountRepository.save(account);
        grantTierItems(userId, account.getCurrentTier().getTierKey());
    }

    @Scheduled(cron = "${accsaber.scheduler.supporter-debit-cron:0 30 4 * * *}")
    @Transactional
    public void dailyDebit() {
        Instant cutoff = Instant.now().minus(BILLING_CYCLE);
        List<SupporterAccount> due = supporterAccountRepository.findActiveTiersDueForDebit(cutoff);
        log.info("Supporter debit: {} accounts due", due.size());
        for (SupporterAccount account : due) {
            try {
                debitOne(account);
            } catch (Exception e) {
                log.error("Failed to debit supporter account {}: {}", account.getUserId(), e.getMessage());
            }
        }
    }

    private void debitOne(SupporterAccount account) {
        int cost = account.getCurrentTier().getMonthlyCostCents();
        int balance = account.getBalanceCents();
        if (balance < cost && withinRenewalGrace(account)) {
            log.info("Supporter account {} balance {}c < tier cost {}c, waiting for a late renewal",
                    account.getUserId(), balance, cost);
            return;
        }
        if (balance >= cost) {
            account.setBalanceCents(balance - cost);
            account.setLastDebitAt(Instant.now());
        } else {
            Optional<SupporterTier> downgrade = highestAffordableTier(balance);
            if (downgrade.isPresent()) {
                log.info("Supporter account {} balance {}c < tier cost {}c, downgrading {} -> {}",
                        account.getUserId(), balance, cost,
                        account.getCurrentTier().getTierKey(), downgrade.get().getTierKey());
                startTier(account, downgrade.get(), balance);
            } else {
                log.info("Supporter account {} balance {}c < tier cost {}c, revoking tier {}",
                        account.getUserId(), balance, cost, account.getCurrentTier().getTierKey());
                account.setCurrentTier(null);
                account.setTierStartedAt(null);
                account.setLastDebitAt(null);
            }
        }
        supporterAccountRepository.save(account);
    }

    private static boolean withinRenewalGrace(SupporterAccount account) {
        return account.getLastDebitAt().plus(BILLING_CYCLE).plus(RENEWAL_GRACE).isAfter(Instant.now());
    }

    private void startTier(SupporterAccount account, SupporterTier tier, int availableCents) {
        int cost = tier.getMonthlyCostCents();
        Instant now = Instant.now();
        account.setCurrentTier(tier);
        account.setTierStartedAt(now);
        account.setLastDebitAt(now);
        account.setBalanceCents(Math.max(0, availableCents - cost));
    }

    private int prorateRemaining(SupporterAccount account) {
        if (account.getLastDebitAt() == null || account.getCurrentTier() == null) {
            return 0;
        }
        Duration elapsed = Duration.between(account.getLastDebitAt(), Instant.now());
        if (elapsed.compareTo(BILLING_CYCLE) >= 0)
            return 0;
        double cost = account.getCurrentTier().getMonthlyCostCents();
        double unused = 1.0 - Rounding.round((double) elapsed.toMillis() / BILLING_CYCLE.toMillis(), 6);
        return (int) (cost * unused);
    }

    private SupporterAccount loadOrCreateAccount(Long userId) {
        return supporterAccountRepository.findById(userId)
                .orElseGet(() -> {
                    User user = userRepository.findById(userId)
                            .orElseThrow(() -> new ResourceNotFoundException("User", userId));
                    return supporterAccountRepository.save(SupporterAccount.builder()
                            .user(user)
                            .build());
                });
    }

    private Optional<SupporterTier> resolveTierByName(String name) {
        if (name == null || name.isBlank())
            return Optional.empty();
        String trimmed = name.trim();
        Optional<SupporterTier> exact = supporterTierRepository.findByDisplayNameIgnoreCase(trimmed);
        if (exact.isPresent())
            return exact;
        String lower = trimmed.toLowerCase();
        return supporterTierRepository.findAllByOrderBySortOrderAsc().stream()
                .filter(t -> lower.contains(t.getTierKey().toLowerCase())
                        || lower.contains(t.getDisplayName().toLowerCase()))
                .reduce((a, b) -> a.getSortOrder() >= b.getSortOrder() ? a : b);
    }

    private Optional<SupporterTier> highestAffordableTier(int cents) {
        return supporterTierRepository.findAllByOrderBySortOrderAsc().stream()
                .filter(t -> t.getMonthlyCostCents() <= cents)
                .reduce((a, b) -> a.getSortOrder() >= b.getSortOrder() ? a : b);
    }

    private boolean isHigherTier(SupporterTier candidate, SupporterTier current) {
        return candidate.getSortOrder() > current.getSortOrder();
    }

    private void grantTierItems(Long userId, String tierKey) {
        Set<TierItemRef> refs = new HashSet<>();
        refs.add(new TierItemRef("profile_border_shape", "Supporter Frame"));
        if (rankOf(tierKey) >= 1) {
            refs.add(new TierItemRef("profile_border_color", "Bronze Supporter Color"));
            refs.add(new TierItemRef("title", "Bronze Helper"));
        }
        if (rankOf(tierKey) >= 2) {
            refs.add(new TierItemRef("profile_border_color", "Silver Supporter Color"));
            refs.add(new TierItemRef("title", "Silver Hero"));
        }
        if (rankOf(tierKey) >= 3) {
            refs.add(new TierItemRef("profile_border_color", "Golden Supporter Color"));
            refs.add(new TierItemRef("title", "Golden Legend"));
        }
        for (TierItemRef ref : refs) {
            Optional<Item> item = itemRepository.findByType_KeyAndNameAndActiveTrue(ref.typeKey, ref.name);
            if (item.isEmpty()) {
                log.warn("Supporter item missing: {} / {}", ref.typeKey, ref.name);
                continue;
            }
            itemAwardService.awardSystem(userId, item.get().getId(), ItemSource.supporter_tier, tierKey,
                    "Supported the platform through Ko-fi.");
        }
    }

    private int rankOf(String tierKey) {
        return switch (tierKey) {
            case "bronze" -> 1;
            case "silver" -> 2;
            case "gold" -> 3;
            default -> 0;
        };
    }

    private record TierItemRef(String typeKey, String name) {
    }

    private static String textOrNull(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static String textOrDefault(JsonNode node, String field, String defaultValue) {
        String v = textOrNull(node, field);
        return v == null ? defaultValue : v;
    }

    private static boolean boolOrFalse(JsonNode node, String field) {
        JsonNode v = node.get(field);
        return v != null && !v.isNull() && v.asBoolean(false);
    }

    private static int parseAmountCents(String raw) {
        if (raw == null || raw.isBlank())
            return 0;
        return (int) Rounding.round(Double.parseDouble(raw) * 100, 0);
    }
}
