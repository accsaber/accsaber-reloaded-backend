package com.accsaber.backend.service.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.exception.ConflictException;
import com.accsaber.backend.exception.TooManyRequestsException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.item.RedeemCodeRequest;
import com.accsaber.backend.model.dto.request.milestone.MilestoneRewardRequest;
import com.accsaber.backend.model.dto.response.item.RedeemCodeResponse;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.item.ItemType;
import com.accsaber.backend.model.entity.item.UserItemLink;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.item.ItemModifierRepository;
import com.accsaber.backend.repository.item.ItemRepository;
import com.accsaber.backend.repository.item.RedeemCodeRedemptionRepository;
import com.accsaber.backend.repository.item.RedeemCodeRepository;
import com.accsaber.backend.repository.item.UnusualEffectRepository;
import com.accsaber.backend.repository.item.UserItemLinkRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.notification.NotificationService;
import com.accsaber.backend.service.player.DuplicateUserService;

import jakarta.persistence.EntityManager;

class RedeemCodeIntegrationTest extends PostgresQueryTest {

    private static final Long PLAYER = 76561190000000701L;
    private static final Long OTHER_PLAYER = 76561190000000702L;

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private RedeemCodeRepository redeemCodeRepository;
    @Autowired
    private RedeemCodeRedemptionRepository redemptionRepository;
    @Autowired
    private ItemRepository itemRepository;
    @Autowired
    private UserItemLinkRepository userItemLinkRepository;
    @Autowired
    private UserRepository userRepository;
    @Autowired
    private ItemModifierRepository itemModifierRepository;
    @Autowired
    private UnusualEffectRepository unusualEffectRepository;
    @Autowired
    private PlatformTransactionManager transactionManager;

    private RedeemCodeService service;
    private ItemType type;
    private Item crate;
    private Item hat;

    @BeforeEach
    void seed() {
        DuplicateUserService duplicateUserService = mock(DuplicateUserService.class);
        when(duplicateUserService.resolvePrimaryUserId(any())).thenAnswer(returnsFirstArg());
        ItemAwardService itemAwardService = new ItemAwardService(itemRepository, userItemLinkRepository,
                userRepository, duplicateUserService, itemModifierRepository, unusualEffectRepository,
                mock(ModifierResolver.class), mock(NotificationService.class), mock(ItemEquipService.class));
        service = new RedeemCodeService(redeemCodeRepository, redemptionRepository, new RewardItems(itemRepository),
                itemAwardService, duplicateUserService, new RedeemRateLimitService(),
                new TransactionTemplate(transactionManager));

        entityManager.persist(User.builder().id(PLAYER).name("Player").country("ES").build());
        entityManager.persist(User.builder().id(OTHER_PLAYER).name("Other").country("ES").build());
        type = ItemType.builder().key("type-" + UUID.randomUUID()).name("Type").build();
        entityManager.persist(type);
        crate = item("Test Crate", true, false);
        hat = item("Test Hat", false, true);
    }

    @Test
    void givesEveryItemWithItsQuantityOncePerPlayer() {
        create("Winter-2026", reward(crate, 2), reward(hat, 1));

        assertThat(service.redeem(PLAYER, " winter-2026 "))
                .extracting(granted -> granted.getItem().getName(), granted -> granted.getQuantity())
                .containsExactlyInAnyOrder(tuple("Test Crate", 2), tuple("Test Hat", 1));
        assertThatThrownBy(() -> service.redeem(PLAYER, "WINTER-2026")).isInstanceOf(ConflictException.class);
        service.redeem(OTHER_PLAYER, "WINTER-2026");

        assertThat(owned(PLAYER)).extracting(link -> link.getItem().getName(), UserItemLink::getQuantity)
                .containsExactlyInAnyOrder(tuple("Test Crate", 2L), tuple("Test Hat", 1L));
        assertThat(owned(OTHER_PLAYER)).hasSize(2);
    }

    @Test
    void theCodeNeverShowsOnTheItem() {
        create("SECRET", reward(crate, 1));

        service.redeem(PLAYER, "SECRET");

        assertThat(owned(PLAYER)).singleElement().satisfies(link -> {
            assertThat(link.getSource()).isEqualTo(ItemSource.redeem_code);
            assertThat(link.getSourceId()).doesNotContain("SECRET");
            assertThat(link.getReason()).doesNotContain("SECRET");
        });
    }

    @Test
    void refusesACodeThatIsTurnedOff() {
        RedeemCodeResponse code = create("CLOSED", reward(crate, 1));
        service.setActive(code.id(), false);

        assertThatThrownBy(() -> service.redeem(PLAYER, "CLOSED")).isInstanceOf(ValidationException.class);
        assertThat(owned(PLAYER)).isEmpty();
    }

    @Test
    void editingReplacesTheRewardsWithoutLettingAnyoneRedeemTwice() {
        RedeemCodeResponse code = create("TYPO", reward(crate, 1));
        service.redeem(PLAYER, "TYPO");
        service.setActive(code.id(), false);
        service.update(code.id(),
                new RedeemCodeRequest("fixed", List.of(reward(crate, 3), reward(hat, 1)), null, null));
        service.setActive(code.id(), true);
        entityManager.flush();
        entityManager.clear();

        assertThatThrownBy(() -> service.redeem(PLAYER, "FIXED")).isInstanceOf(ConflictException.class);
        service.redeem(OTHER_PLAYER, "FIXED");

        assertThat(owned(PLAYER)).extracting(UserItemLink::getQuantity).containsExactly(1L);
        assertThat(owned(OTHER_PLAYER)).extracting(link -> link.getItem().getName(), UserItemLink::getQuantity)
                .containsExactlyInAnyOrder(tuple("Test Crate", 3L), tuple("Test Hat", 1L));
    }

    @Test
    void anExpiredCodeIsRefusedUntilItsEndIsMoved() {
        Instant now = Instant.now();
        RedeemCodeResponse code = service.create(
                new RedeemCodeRequest("XMAS", List.of(reward(crate, 1)), null, now.minus(Duration.ofDays(1))));

        assertThatThrownBy(() -> service.redeem(PLAYER, "XMAS")).isInstanceOf(ValidationException.class)
                .hasMessageContaining("expired");
        service.update(code.id(), new RedeemCodeRequest(null, null, null, now.plus(Duration.ofDays(1))));

        assertThat(service.redeem(PLAYER, "XMAS")).hasSize(1);
    }

    @Test
    void aPlannedCodeLooksInvalidUntilItStarts() {
        Instant now = Instant.now();
        RedeemCodeResponse code = service.create(new RedeemCodeRequest("PLANNED", List.of(reward(crate, 1)),
                now.plus(Duration.ofDays(1)), now.plus(Duration.ofDays(2))));

        assertThatThrownBy(() -> service.redeem(PLAYER, "PLANNED")).isInstanceOf(ValidationException.class)
                .hasMessageContaining("isn't valid");
        service.update(code.id(), new RedeemCodeRequest(null, null, now.minus(Duration.ofDays(1)), null));

        assertThat(service.redeem(PLAYER, "PLANNED")).hasSize(1);
    }

    @Test
    void anEditCannotMoveTheEndBeforeTheStart() {
        Instant now = Instant.now();
        RedeemCodeResponse code = service.create(new RedeemCodeRequest("WINDOW", List.of(reward(crate, 1)),
                now.plus(Duration.ofDays(2)), null));

        assertThatThrownBy(() -> service.update(code.id(),
                new RedeemCodeRequest(null, null, null, now.plus(Duration.ofDays(1)))))
                .isInstanceOf(ValidationException.class);
    }

    @Test
    void aLiveCodeCannotBeEdited() {
        RedeemCodeResponse code = create("LIVE", reward(crate, 1));

        assertThatThrownBy(() -> service.update(code.id(), new RedeemCodeRequest("OTHER", null, null, null)))
                .isInstanceOf(ConflictException.class);
    }

    @Test
    void aCodeWithNothingToGiveIsRefused() {
        create("FIRST", reward(hat, 1));
        create("SECOND", reward(hat, 1));
        service.redeem(PLAYER, "FIRST");

        assertThatThrownBy(() -> service.redeem(PLAYER, "SECOND")).isInstanceOf(ConflictException.class)
                .hasMessageContaining("can't receive");
    }

    @Test
    void guessingIsRateLimited() {
        for (int i = 0; i < 10; i++) {
            assertThatThrownBy(() -> service.redeem(PLAYER, "GUESS")).isInstanceOf(ValidationException.class);
        }

        assertThatThrownBy(() -> service.redeem(PLAYER, "GUESS")).isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void staffSeeHowManyAndWhoRedeemedEachCode() {
        RedeemCodeResponse popular = create("POPULAR", reward(crate, 1), reward(hat, 1));
        RedeemCodeResponse unused = create("UNUSED", reward(crate, 1));
        service.redeem(PLAYER, "POPULAR");
        service.redeem(OTHER_PLAYER, "POPULAR");

        assertThat(service.findAll()).extracting(RedeemCodeResponse::code, RedeemCodeResponse::redemptions)
                .containsExactlyInAnyOrder(tuple("POPULAR", 2L), tuple("UNUSED", 0L));
        assertThat(service.setActive(popular.id(), false).redemptions()).isEqualTo(2);
        assertThat(service.findRedemptions(popular.id(), PageRequest.of(0, 20)))
                .extracting(redemption -> redemption.player().id())
                .containsExactlyInAnyOrder(PLAYER.toString(), OTHER_PLAYER.toString());
        assertThat(service.findRedemptions(unused.id(), PageRequest.of(0, 20))).isEmpty();
    }

    @Test
    void refusesTwoOfAUniqueItem() {
        assertThatThrownBy(() -> create("DOUBLE", reward(hat, 2))).isInstanceOf(ValidationException.class);
    }

    private RedeemCodeResponse create(String code, MilestoneRewardRequest... rewards) {
        RedeemCodeResponse created = service.create(new RedeemCodeRequest(code, List.of(rewards), null, null));
        entityManager.flush();
        entityManager.clear();
        return created;
    }

    private List<UserItemLink> owned(Long userId) {
        entityManager.flush();
        entityManager.clear();
        return entityManager.createQuery("SELECT l FROM UserItemLink l WHERE l.user.id = :userId", UserItemLink.class)
                .setParameter("userId", userId)
                .getResultList();
    }

    private Item item(String name, boolean stackable, boolean uniquePerUser) {
        Item item = Item.builder().type(type).name(name).stackable(stackable).uniquePerUser(uniquePerUser)
                .serialized(false).build();
        entityManager.persist(item);
        return item;
    }

    private static MilestoneRewardRequest reward(Item item, int quantity) {
        MilestoneRewardRequest reward = new MilestoneRewardRequest();
        reward.setItemId(item.getId());
        reward.setQuantity(quantity);
        return reward;
    }
}
