package com.accsaber.backend.service.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.accsaber.backend.exception.ForbiddenException;
import com.accsaber.backend.exception.TooManyRequestsException;
import com.accsaber.backend.exception.ValidationException;
import com.accsaber.backend.model.dto.request.chat.BridgedMessageRequest;
import com.accsaber.backend.model.entity.user.User;
import com.accsaber.backend.repository.user.UserRepository;
import com.accsaber.backend.service.discord.DiscordLinkService;
import com.accsaber.backend.service.media.AttachmentStore;
import com.accsaber.backend.service.media.MediaProcessingException;

class ChatBridgeTest {

    private static final UUID APP = UUID.randomUUID();
    private static final String AVATAR = "https://cdn.discordapp.com/avatars/1/a.png";
    private static final String IMAGE = "https://cdn.discordapp.com/attachments/1/2/shot.png";

    private final DiscordLinkService links = mock(DiscordLinkService.class);
    private final UserRepository users = mock(UserRepository.class);
    private final AttachmentStore media = mock(AttachmentStore.class);
    private final ChatBridge bridge = new ChatBridge(links, users, media, new BridgedMessageRateLimitService());

    private void linked(boolean banned) {
        User player = User.builder().id(7L).banned(banned).build();
        when(links.findUserId("111111")).thenReturn(Optional.of(7L));
        when(users.requireActive(7L)).thenReturn(player);
    }

    @Test
    void aLinkedAccountPostsAsItsPlayerUnlessTheChatSaysOtherwiseAndABannedOneCannot() {
        linked(false);
        BridgedMessageRequest request = new BridgedMessageRequest("111111", "Steve", AVATAR, "gg", null);

        assertThat(bridge.toPost(APP, request, id -> true))
                .isEqualTo(new ChatPost(7L, "gg", APP, null, null, List.of()));
        assertThat(bridge.toPost(APP, request, id -> false))
                .isEqualTo(new ChatPost(null, "gg", APP, "Steve", AVATAR, List.of()));
        linked(true);
        assertThatThrownBy(() -> bridge.toPost(APP, request, id -> true)).isInstanceOf(ForbiddenException.class);
    }

    @Test
    void anUnlinkedAccountKeepsItsDiscordNameAndItsFilesMoveToTheCdn() {
        String zip = "https://cdn.discordapp.com/attachments/1/2/map.zip";
        String huge = "https://cdn.discordapp.com/attachments/1/2/huge.zip";
        when(media.mirror(IMAGE)).thenReturn("https://cdn/chat/x.webp");
        when(media.mirror(zip)).thenReturn("https://cdn/chat/k/map.zip");
        when(media.mirror(huge)).thenThrow(new MediaProcessingException("too large"));

        ChatPost post = bridge.toPost(APP,
                new BridgedMessageRequest("222222", "Steve", AVATAR, null, List.of(
                        new com.accsaber.backend.model.entity.chat.ChatAttachment(IMAGE, null, 800, 600), new com.accsaber.backend.model.entity.chat.ChatAttachment(zip, "map.zip", null, null),
                        new com.accsaber.backend.model.entity.chat.ChatAttachment(huge, null, null, null))),
                id -> true);

        assertThat(post).isEqualTo(new ChatPost(null, null, APP, "Steve", AVATAR,
                List.of(new com.accsaber.backend.model.entity.chat.ChatAttachment("https://cdn/chat/x.webp", "shot.png", 800, 600),
                        new com.accsaber.backend.model.entity.chat.ChatAttachment("https://cdn/chat/k/map.zip", "map.zip", null, null),
                        new com.accsaber.backend.model.entity.chat.ChatAttachment(huge, "huge.zip", null, null))));
    }

    @Test
    void oneDiscordAccountSendsThreeMessagesASecond() {
        BridgedMessageRequest request = new BridgedMessageRequest("333333", "Steve", null, "gg", null);
        for (int i = 0; i < 3; i++) {
            bridge.toPost(APP, request, id -> true);
        }

        assertThatThrownBy(() -> bridge.toPost(APP, request, id -> true))
                .isInstanceOf(TooManyRequestsException.class);
    }

    @Test
    void onlyDiscordUrlsAreFetchedAndAnEmptyMessageIsRefused() {
        assertThatThrownBy(() -> bridge.toPost(APP, new BridgedMessageRequest("222222", "Steve", null, "gg",
                List.of(new com.accsaber.backend.model.entity.chat.ChatAttachment("https://evil.example/x.png", null, null,
                        null))), id -> true)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> bridge.toPost(APP, new BridgedMessageRequest("222222", "Steve",
                "http://169.254.169.254/latest", "gg", null), id -> true)).isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> bridge.toPost(APP, new BridgedMessageRequest("222222", "Steve", null, " ", null),
                id -> true)).isInstanceOf(ValidationException.class);
        verifyNoInteractions(media);
    }
}
