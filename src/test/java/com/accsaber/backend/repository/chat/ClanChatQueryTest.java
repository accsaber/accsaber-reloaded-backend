package com.accsaber.backend.repository.chat;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

import org.hibernate.Hibernate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.PageRequest;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.chat.ChatEvent;
import com.accsaber.backend.model.entity.chat.ChatMessage;
import com.accsaber.backend.model.entity.clan.Clan;
import com.accsaber.backend.model.entity.user.User;

import jakarta.persistence.EntityManager;

class ClanChatQueryTest extends PostgresQueryTest {

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private ChatMessageRepository chatRepository;

    private UUID clanId;
    private Instant before;

    @BeforeEach
    void seed() {
        before = Instant.now().minus(1, ChronoUnit.MINUTES);
        User reader = user(1L);
        User other = user(2L);
        Clan clan = Clan.builder().name("Owls").tag("OWL").slug("owls").build();
        entityManager.persist(clan);
        clanId = clan.getId();
        message(clan, reader, "mine");
        message(clan, other, "hi");
        message(clan, other, "there");
        entityManager.persist(ChatMessage.builder().clan(clan).event(ChatEvent.member_joined).build());
        entityManager.flush();
        entityManager.clear();
    }

    @Test
    @DisplayName("counts messages after since that the reader did not write up to the cap, events kept or split out")
    void countsOthersMessagesUpToTheCap() {
        assertThat(chatRepository.countClanUnread(clanId, 1L, before, null, 99)).isEqualTo(3);
        assertThat(chatRepository.countClanUnread(clanId, 1L, before, false, 99)).isEqualTo(2);
        assertThat(chatRepository.countClanUnread(clanId, 1L, before, true, 99)).isEqualTo(1);
        assertThat(chatRepository.countClanUnread(clanId, 1L, before, null, 2)).isEqualTo(2);
        assertThat(chatRepository.countClanUnread(clanId, 1L, Instant.now().plus(1, ChronoUnit.MINUTES), null, 99))
                .isZero();
    }

    @Test
    @DisplayName("a page of messages comes with the relaying application loaded, so reading it needs no session")
    void relayedMessagesCarryTheirApplication() {
        Application bot = Application.builder().owner(entityManager.find(User.class, 1L)).name("Arbot").build();
        entityManager.persist(bot);
        entityManager.persist(ChatMessage.builder().clan(entityManager.find(Clan.class, clanId))
                .user(entityManager.find(User.class, 2L)).application(bot)
                .content("relayed").build());
        entityManager.flush();
        entityManager.clear();

        ChatMessage relayed = chatRepository.findByClan_IdOrderByCreatedAtDesc(clanId, PageRequest.of(0, 10))
                .getContent().stream().filter(message -> "relayed".equals(message.getContent())).findFirst()
                .orElseThrow();

        assertThat(Hibernate.isInitialized(relayed.getApplication())).isTrue();
    }

    @Test
    @DisplayName("latest message time is the newest row, or null for an empty clan")
    void latestMessageTime() {
        assertThat(chatRepository.findLatestClanMessageAt(clanId, null)).isAfter(before);
        assertThat(chatRepository.findLatestClanMessageAt(clanId, false)).isAfter(before);
        assertThat(chatRepository.findLatestClanMessageAt(UUID.randomUUID(), null)).isNull();
    }

    private User user(long id) {
        User user = User.builder().id(id).name("Player " + id).country("ES").build();
        entityManager.persist(user);
        return user;
    }

    private void message(Clan clan, User author, String content) {
        entityManager.persist(ChatMessage.builder().clan(clan).user(author).content(content).build());
    }
}
