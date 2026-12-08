package com.accsaber.backend.service.supporter;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.item.ItemType;
import com.accsaber.backend.model.entity.supporter.SupporterAccount;
import com.accsaber.backend.model.entity.supporter.SupporterTier;
import com.accsaber.backend.repository.item.ItemRepository;
import com.accsaber.backend.repository.item.UserItemLinkRepository;
import com.accsaber.backend.repository.supporter.SupporterAccountRepository;
import com.accsaber.backend.service.item.ItemAwardService;

@ExtendWith(MockitoExtension.class)
class SupporterItemServiceTest {

    private static final SupporterTier BRONZE = SupporterTier.builder()
            .tierKey("bronze").displayName("Bronze").monthlyCostCents(399).sortOrder(1).build();
    private static final String REASON = "Supported the platform through Ko-fi.";

    @Mock
    private SupporterAccountRepository supporterAccountRepository;
    @Mock
    private ItemRepository itemRepository;
    @Mock
    private UserItemLinkRepository userItemLinkRepository;
    @Mock
    private ItemAwardService itemAwardService;

    private SupporterItemService service;

    private final Item bronzeColor = item("profile_border_color", "Bronze Afterglow");
    private final Item bronzeTitle = item("title", "1UP");
    private final Item silverTitle = item("title", "2UP");

    @BeforeEach
    void setUp() {
        service = new SupporterItemService(supporterAccountRepository, itemRepository, userItemLinkRepository,
                itemAwardService);
        when(itemRepository.findActiveByNames(any())).thenReturn(List.of(bronzeColor, bronzeTitle, silverTitle));
    }

    private static Item item(String typeKey, String name) {
        return Item.builder().id(UUID.randomUUID()).name(name).type(ItemType.builder().key(typeKey).build()).build();
    }

    @Test
    void aClaimGivesTheItemsUpToTheTierAndNothingAboveIt() {
        service.grant(1L, BRONZE);

        verify(itemAwardService).awardSystem(1L, bronzeColor.getId(), ItemSource.supporter_tier, "bronze", REASON);
        verify(itemAwardService).awardSystem(1L, bronzeTitle.getId(), ItemSource.supporter_tier, "bronze", REASON);
        verifyNoMoreInteractions(itemAwardService);
    }

    @Test
    void theDailySyncGivesAnActiveSupporterOnlyTheTierItemsTheyDoNotOwn() {
        Instant now = Instant.now();
        SupporterAccount account = SupporterAccount.builder()
                .userId(1L).balanceCents(0).currentTier(BRONZE).tierStartedAt(now).lastDebitAt(now).build();
        when(supporterAccountRepository.findActive()).thenReturn(List.of(account));
        when(userItemLinkRepository.findOwnedPairs(any(), any()))
                .thenReturn(List.<Object[]>of(new Object[] { 1L, bronzeColor.getId() }));

        service.grantMissing();

        verify(itemAwardService).awardSystem(1L, bronzeTitle.getId(), ItemSource.supporter_tier, "bronze", REASON);
        verifyNoMoreInteractions(itemAwardService);
    }
}
