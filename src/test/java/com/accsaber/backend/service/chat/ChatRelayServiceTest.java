package com.accsaber.backend.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.dto.request.chat.BridgedMessageRequest;
import com.accsaber.backend.model.dto.request.chat.ChatRelayRequest;
import com.accsaber.backend.model.entity.chat.ChatRelay;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.application.ApplicationRepository;
import com.accsaber.backend.repository.chat.ChatRelayRepository;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.security.PlayerUserDetails;
import com.accsaber.backend.service.campaign.CampaignChatChannel;
import com.accsaber.backend.service.clan.ClanChatChannel;

class ChatRelayServiceTest {

    private static final UUID APP = UUID.randomUUID();
    private static final UUID CLAN = UUID.randomUUID();
    private static final UUID RELAY = UUID.randomUUID();

    private final ChatRelayRepository relays = mock(ChatRelayRepository.class);
    private final ChatService chat = mock(ChatService.class);
    private final ChatBridge bridge = mock(ChatBridge.class);
    private final ClanChatChannel clanChannel = mock(ClanChatChannel.class);
    private final com.accsaber.backend.service.player.DuplicateUserService duplicates = mock(
            com.accsaber.backend.service.player.DuplicateUserService.class);
    private final ChatRelayService service = new ChatRelayService(relays, chat, bridge, clanChannel,
            mock(CampaignChatChannel.class),
            new ChatRelayMapper(mock(ApplicationRepository.class), mock(UserRepository.class),
                    mock(com.accsaber.backend.repository.clan.ClanRepository.class),
                    mock(com.accsaber.backend.service.clan.ClanCosmeticService.class),
                    mock(com.accsaber.backend.service.campaign.CampaignService.class)),
            duplicates);

    private final ChatRelay relay = ChatRelay.builder().id(RELAY).applicationId(APP).clanId(CLAN).enabledBy(7L)
            .externalId("900").label("Owls #chat").build();

    @BeforeEach
    void setUp() {
        when(relays.require(RELAY)).thenReturn(relay);
        when(relays.save(any())).thenAnswer(call -> call.getArgument(0));
    }

    @Test
    void aRelayNeedsALinkedAccountThatMayRelayTheChat() {
        ChatRelayRequest request = new ChatRelayRequest(CLAN, null, "111111", "900", "Owls #chat");
        when(bridge.linkedPlayer("111111")).thenReturn(null, 7L, 7L);

        assertThatThrownBy(() -> service.create(APP, request)).isInstanceOf(ForbiddenException.class);

        doThrow(new ForbiddenException("no")).when(clanChannel).assertRelayAllowed(CLAN, 7L);
        assertThatThrownBy(() -> service.create(APP, request)).isInstanceOf(ForbiddenException.class);
        verify(relays, never()).save(any());

        org.mockito.Mockito.doNothing().when(clanChannel).assertRelayAllowed(CLAN, 7L);
        assertThat(service.create(APP, request).label()).isEqualTo("Owls #chat");
    }

    @Test
    @SuppressWarnings("unchecked")
    void anApplicationOnlyPostsThroughItsOwnRelayAndOutsidersKeepTheirDiscordName() {
        BridgedMessageRequest message = new BridgedMessageRequest("111111", "Steve", null, "gg", null);
        assertThatThrownBy(() -> service.post(UUID.randomUUID(), RELAY, message))
                .isInstanceOf(ResourceNotFoundException.class);

        doThrow(new ForbiddenException("no")).when(clanChannel).assertParticipant(CLAN, 8L);
        service.post(APP, RELAY, message);

        ArgumentCaptor<Predicate<Long>> asPlayer = ArgumentCaptor.forClass(Predicate.class);
        verify(bridge).toPost(eq(APP), eq(message), asPlayer.capture());
        assertThat(asPlayer.getValue().test(7L)).isTrue();
        assertThat(asPlayer.getValue().test(8L)).isFalse();
        verify(chat).relay(eq(clanChannel), eq(CLAN), any());
    }

    @Test
    void leadershipTurnsARelayOffAndAMemberCannot() {
        PlayerUserDetails member = new PlayerUserDetails(User.builder().id(9L).build());
        when(duplicates.resolvePrimaryUserId(9L)).thenReturn(9L);
        doThrow(new ForbiddenException("no")).when(clanChannel).assertRelayAllowed(CLAN, 9L);

        assertThatThrownBy(() -> service.delete(member, RELAY)).isInstanceOf(ForbiddenException.class);
        verify(relays, never()).delete(any());

        service.delete(APP, RELAY);
        verify(relays).delete(relay);
    }
}
