package com.accsaber.backend.service.item;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.AdditionalAnswers.returnsFirstArg;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.dto.request.item.CreateTradeRequest;
import com.accsaber.backend.model.dto.response.item.TradeResponse;
import com.accsaber.backend.model.entity.item.Item;
import com.accsaber.backend.model.entity.item.ItemSource;
import com.accsaber.backend.model.entity.item.ItemType;
import com.accsaber.backend.model.entity.item.UserItemLink;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.item.UserItemLinkRepository;
import com.accsaber.backend.repository.item.UserItemTradeItemRepository;
import com.accsaber.backend.repository.item.UserItemTradeRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.notification.NotificationService;
import com.accsaber.backend.service.player.DuplicateUserService;

import jakarta.persistence.EntityManager;

class ItemTradeIntegrationTest extends PostgresQueryTest {

    private static final Long SENDER = 76561190000000601L;
    private static final Long RECIPIENT = 76561190000000602L;

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private UserItemTradeRepository tradeRepository;
    @Autowired
    private UserItemTradeItemRepository tradeItemRepository;
    @Autowired
    private UserItemLinkRepository userItemLinkRepository;
    @Autowired
    private UserRepository userRepository;

    private ItemTradeService service;
    private TradeResponse created;

    @BeforeEach
    void offerTwoItems() {
        DuplicateUserService duplicateUserService = mock(DuplicateUserService.class);
        when(duplicateUserService.resolvePrimaryUserId(any())).thenAnswer(returnsFirstArg());
        service = new ItemTradeService(tradeRepository, tradeItemRepository, userItemLinkRepository, userRepository,
                duplicateUserService, mock(ItemTransferService.class), mock(EssenceLedgerService.class),
                mock(NotificationService.class), mock(ApplicationEventPublisher.class));

        User sender = User.builder().id(SENDER).name("Sender").country("ES").build();
        entityManager.persist(sender);
        entityManager.persist(User.builder().id(RECIPIENT).name("Recipient").country("ES").build());
        ItemType type = ItemType.builder().key("hat-" + UUID.randomUUID()).name("Hat").build();
        entityManager.persist(type);
        List<CreateTradeRequest.TradeItem> offered = List.of(offer(sender, type, "Top Hat"),
                offer(sender, type, "Cap"));
        entityManager.flush();
        entityManager.clear();

        created = service.create(SENDER, RECIPIENT, offered, List.of(), 0L, 0L, null);
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    @DisplayName("a new offer comes back with its creation time and every item")
    void createReturnsTheStoredOffer() {
        assertThat(created.getCreatedAt()).isNotNull();
        assertThat(created.getOfferedItems()).extracting(entry -> entry.getItem().getName())
                .containsExactlyInAnyOrder("Top Hat", "Cap");
    }

    @Test
    @DisplayName("a cancelled offer names both players after the session is gone")
    void cancelReturnsBothPlayers() {
        assertResolved(service.cancel(created.getId(), SENDER), "cancelled");
    }

    @Test
    @DisplayName("a declined offer names both players after the session is gone")
    void declineReturnsBothPlayers() {
        assertResolved(service.decline(created.getId(), RECIPIENT), "declined");
    }

    private void assertResolved(TradeResponse response, String status) {
        entityManager.flush();
        entityManager.clear();
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getFromUser().name()).isEqualTo("Sender");
        assertThat(response.getToUser().name()).isEqualTo("Recipient");
    }

    private CreateTradeRequest.TradeItem offer(User owner, ItemType type, String name) {
        Item item = Item.builder().type(type).name(name).tradeable(true).build();
        entityManager.persist(item);
        UserItemLink link = UserItemLink.builder().user(owner).item(item).source(ItemSource.crate_drop).build();
        entityManager.persist(link);
        CreateTradeRequest.TradeItem offer = new CreateTradeRequest.TradeItem();
        offer.setUserItemLinkId(link.getId());
        offer.setQuantity(1L);
        return offer;
    }
}
