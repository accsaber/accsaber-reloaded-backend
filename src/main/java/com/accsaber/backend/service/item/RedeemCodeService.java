package com.accsaber.backend.service.item;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.exception.TooManyRequestsException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.item.RedeemCodeRequest;
import com.accsaber.backend.model.dto.request.milestone.MilestoneRewardRequest;
import com.accsaber.backend.model.dto.response.item.RedeemCodeResponse;
import com.accsaber.backend.model.dto.response.item.RedemptionResponse;
import com.accsaber.backend.model.dto.response.milestone.MilestoneRewardResponse;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.item.RedeemCode;
import com.accsaber.backend.repository.item.RedeemCodeRedemptionRepository;
import com.accsaber.backend.repository.item.RedeemCodeRedemptionRepository.CodeCount;
import com.accsaber.backend.repository.item.RedeemCodeRepository;
import com.accsaber.backend.service.player.DuplicateUserService;
import com.accsaber.backend.util.TimeRangeUtil;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class RedeemCodeService {

    private final RedeemCodeRepository redeemCodeRepository;
    private final RedeemCodeRedemptionRepository redemptionRepository;
    private final RewardItems rewardItems;
    private final ItemAwardService itemAwardService;
    private final DuplicateUserService duplicateUserService;
    private final RedeemRateLimitService rateLimitService;
    private final TransactionTemplate transactionTemplate;

    @Transactional(readOnly = true)
    public List<RedeemCodeResponse> findAll() {
        Map<UUID, Long> redemptions = redemptionRepository.countPerCode().stream()
                .collect(Collectors.toMap(CodeCount::getCodeId, CodeCount::getRedemptions));
        return redeemCodeRepository.findAllWithRewards().stream()
                .map(code -> ItemMapper.toRedeemCodeResponse(code, redemptions.getOrDefault(code.getId(), 0L)))
                .toList();
    }

    @Transactional(readOnly = true)
    public Page<RedemptionResponse> findRedemptions(UUID id, Pageable pageable) {
        if (!redeemCodeRepository.existsById(id)) {
            throw new ResourceNotFoundException("Redeem code", id);
        }
        return redemptionRepository.findByRedeemCodeId(id, pageable).map(ItemMapper::toRedemptionResponse);
    }

    @Transactional
    public RedeemCodeResponse create(RedeemCodeRequest request) {
        RedeemCode code = RedeemCode.builder()
                .code(requireUnused(request.code()))
                .rewards(toRewards(request.rewards()))
                .build();
        applyWindow(code, request);
        return ItemMapper.toRedeemCodeResponse(redeemCodeRepository.saveAndFlush(code), 0);
    }

    @Transactional
    public RedeemCodeResponse update(UUID id, RedeemCodeRequest request) {
        RedeemCode code = redeemCodeRepository.requireForUpdate(id);
        if (code.isLive(Instant.now())) {
            throw new ConflictException("Turn this code off before you edit it");
        }
        if (request.code() != null && !normalize(request.code()).equals(code.getCode())) {
            code.setCode(requireUnused(request.code()));
        }
        if (request.rewards() != null) {
            code.setRewards(toRewards(request.rewards()));
        }
        applyWindow(code, request);
        return ItemMapper.toRedeemCodeResponse(code, redemptionRepository.countByRedeemCodeId(id));
    }

    @Transactional
    public RedeemCodeResponse setActive(UUID id, boolean active) {
        RedeemCode code = redeemCodeRepository.requireForUpdate(id);
        code.setActive(active);
        return ItemMapper.toRedeemCodeResponse(code, redemptionRepository.countByRedeemCodeId(id));
    }

    public List<MilestoneRewardResponse> redeem(Long userId, String code) {
        Long resolved = duplicateUserService.resolvePrimaryUserId(userId);
        if (!rateLimitService.tryAcquire(resolved)) {
            throw new TooManyRequestsException("Too many codes tried. Try again in 10 minutes");
        }
        return transactionTemplate.execute(status -> claimAndAward(resolved, normalize(code)));
    }

    private List<MilestoneRewardResponse> claimAndAward(Long userId, String normalized) {
        Instant now = Instant.now();
        RedeemCode code = redeemCodeRepository.findByCodeAndActiveTrue(normalized)
                .filter(found -> found.hasStarted(now))
                .orElseThrow(() -> new ValidationException("code", "This code isn't valid"));
        if (!code.isLive(now)) {
            throw new ValidationException("code", "This code has expired");
        }
        if (redemptionRepository.claim(userId, code.getId()) == 0) {
            throw new ConflictException("You already redeemed this code");
        }
        List<MilestoneRewardResponse> granted = code.getRewards().stream()
                .map(reward -> award(userId, code.getId(), reward))
                .flatMap(Optional::stream)
                .toList();
        if (granted.isEmpty()) {
            throw new ConflictException("You can't receive anything from this code right now");
        }
        return granted;
    }

    private Optional<MilestoneRewardResponse> award(Long userId, UUID codeId, RedeemCode.Reward reward) {
        return itemAwardService.awardSystem(userId, reward.getItem().getId(), ItemSource.redeem_code,
                codeId.toString(), "Redeemed a code", reward.getQuantity())
                .map(link -> ItemMapper.toRewardResponse(link.getItem(), reward.getQuantity()));
    }

    private static void applyWindow(RedeemCode code, RedeemCodeRequest request) {
        if (request.startsAt() != null) {
            code.setStartsAt(request.startsAt());
        }
        if (request.endsAt() != null) {
            code.setEndsAt(request.endsAt());
        }
        TimeRangeUtil.requireEndAfterStart(code.getStartsAt(), code.getEndsAt());
    }

    private String requireUnused(String requested) {
        String code = normalize(requested);
        if (redeemCodeRepository.existsByCode(code)) {
            throw new ConflictException("Redeem code", code);
        }
        return code;
    }

    private List<RedeemCode.Reward> toRewards(List<MilestoneRewardRequest> rewards) {
        Map<UUID, Item> items = rewardItems.load(rewards);
        return rewards.stream()
                .map(reward -> toReward(items.get(reward.getItemId()), reward.getQuantity()))
                .toList();
    }

    private static RedeemCode.Reward toReward(Item item, int quantity) {
        if (item.isDeprecated() || item.getType().isClanCosmetic()) {
            throw new ValidationException("rewards", "'" + item.getName() + "' can't be given to a player");
        }
        if (item.isUniquePerUser() && quantity > 1) {
            throw new ValidationException("rewards", "a player can only own one '" + item.getName() + "'");
        }
        return new RedeemCode.Reward(item, quantity);
    }

    private static String normalize(String code) {
        return code.trim().toUpperCase(Locale.ROOT);
    }
}
