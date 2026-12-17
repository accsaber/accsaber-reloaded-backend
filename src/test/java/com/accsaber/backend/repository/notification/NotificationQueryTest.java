package com.accsaber.backend.repository.notification;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import com.accsaber.backend.PostgresQueryTest;
import com.accsaber.backend.model.entity.notification.Notification;
import com.accsaber.backend.model.entity.notification.NotificationType;
import com.accsaber.backend.model.entity.user.User;

import jakarta.persistence.EntityManager;

class NotificationQueryTest extends PostgresQueryTest {

    @Autowired
    private EntityManager entityManager;
    @Autowired
    private NotificationRepository notificationRepository;

    @Test
    @DisplayName("clearing by link removes only that player's notification of that type for that link")
    void deleteByLink() {
        User owner = user(1L);
        User other = user(2L);
        notification(owner, NotificationType.item_earned, "/opened");
        Notification otherCrate = notification(owner, NotificationType.item_earned, "/unopened");
        Notification otherType = notification(owner, NotificationType.server, "/opened");
        Notification otherPlayer = notification(other, NotificationType.item_earned, "/opened");

        notificationRepository.deleteByLink(1L, NotificationType.item_earned, "/opened");
        entityManager.clear();

        assertThat(notificationRepository.findAll()).extracting(Notification::getId)
                .containsExactlyInAnyOrder(otherCrate.getId(), otherType.getId(), otherPlayer.getId());
    }

    private Notification notification(User user, NotificationType type, String linkTo) {
        Notification notification = Notification.builder().user(user).type(type).title("title").linkTo(linkTo).build();
        entityManager.persist(notification);
        return notification;
    }

    private User user(long id) {
        User user = User.builder().id(id).name("Player " + id).country("ES").build();
        entityManager.persist(user);
        return user;
    }
}
