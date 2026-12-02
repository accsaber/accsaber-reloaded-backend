package com.accsaber.backend.service.supporter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.accsaber.backend.model.entity.supporter.SupporterAccount;
import com.accsaber.backend.model.entity.supporter.SupporterTier;
import com.accsaber.backend.repository.item.ItemRepository;
import com.accsaber.backend.repository.supporter.KofiEventRepository;
import com.accsaber.backend.repository.supporter.SupporterAccountRepository;
import com.accsaber.backend.repository.supporter.SupporterTierRepository;
import com.accsaber.backend.repository.user.OauthConnectionRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.item.ItemAwardService;

@ExtendWith(MockitoExtension.class)
class SupporterServiceTest {

    private static final SupporterTier BRONZE = SupporterTier.builder()
            .tierKey("bronze").displayName("Bronze").monthlyCostCents(399).sortOrder(1).build();

    @Mock
    private KofiEventRepository kofiEventRepository;
    @Mock
    private SupporterAccountRepository supporterAccountRepository;
    @Mock
    private SupporterTierRepository supporterTierRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private ItemRepository itemRepository;
    @Mock
    private ItemAwardService itemAwardService;
    @Mock
    private OauthConnectionRepository oauthConnectionRepository;

    private SupporterService service;

    @BeforeEach
    void setUp() {
        service = new SupporterService(kofiEventRepository, supporterAccountRepository, supporterTierRepository,
                userRepository, itemRepository, itemAwardService, oauthConnectionRepository);
    }

    private SupporterAccount dueAccount(int balanceCents, Duration sinceLastDebit) {
        Instant lastDebit = Instant.now().minus(sinceLastDebit);
        SupporterAccount account = SupporterAccount.builder()
                .userId(1L).balanceCents(balanceCents).currentTier(BRONZE)
                .tierStartedAt(lastDebit).lastDebitAt(lastDebit).build();
        when(supporterAccountRepository.findActiveTiersDueForDebit(any())).thenReturn(List.of(account));
        return account;
    }

    @Nested
    class DailyDebit {

        @Test
        void aRenewalThatHasNotArrivedYetKeepsTheTierAndItsStartDate() {
            SupporterAccount account = dueAccount(0, Duration.ofDays(31));
            Instant startedAt = account.getTierStartedAt();

            service.dailyDebit();

            assertThat(account.getCurrentTier()).isEqualTo(BRONZE);
            assertThat(account.getTierStartedAt()).isEqualTo(startedAt);
            assertThat(account.getLastDebitAt()).isEqualTo(startedAt);
        }

        @Test
        void aSubscriptionThatStaysUnpaidPastTheGraceIsRevoked() {
            SupporterAccount account = dueAccount(0, Duration.ofDays(36));
            when(supporterTierRepository.findAllByOrderBySortOrderAsc()).thenReturn(List.of(BRONZE));

            service.dailyDebit();

            assertThat(account.getCurrentTier()).isNull();
        }

        @Test
        void aPaidRenewalIsDebitedAndKeepsTheStartDate() {
            SupporterAccount account = dueAccount(399, Duration.ofDays(31));
            Instant startedAt = account.getTierStartedAt();

            service.dailyDebit();

            assertThat(account.getBalanceCents()).isZero();
            assertThat(account.getTierStartedAt()).isEqualTo(startedAt);
            assertThat(account.getLastDebitAt()).isAfter(startedAt);
        }
    }
}
