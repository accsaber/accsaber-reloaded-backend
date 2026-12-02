package com.accsaber.backend.repository.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.entity.application.Application;
import com.accsaber.backend.model.entity.user.User;

public interface ApplicationRepository extends JpaRepository<Application, UUID> {

    @EntityGraph(attributePaths = "owner")
    Optional<Application> findByIdAndActiveTrue(UUID id);

    default Application requireActive(UUID id) {
        return findByIdAndActiveTrue(id).orElseThrow(() -> new ResourceNotFoundException("Application", id));
    }

    default Application require(UUID id) {
        return findById(id).orElseThrow(() -> new ResourceNotFoundException("Application", id));
    }

    interface AdminRow {

        Application getApplication();

        User getOwner();

        long getAuthorizedPlayers();

        long getWebhooks();
    }

    @Query(value = """
            SELECT a AS application,
                   o AS owner,
                   (SELECT COUNT(g) FROM ApplicationGrant g WHERE g.application = a) AS authorizedPlayers,
                   (SELECT COUNT(w) FROM WebhookSubscription w WHERE w.applicationId = a.id) AS webhooks
            FROM Application a JOIN a.owner o
            WHERE (:active IS NULL OR a.active = :active)
              AND (CAST(:search AS string) IS NULL
                   OR search_normalize(a.name) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')
                   OR o.id IN (SELECT sn.userId FROM UserSearchName sn
                               WHERE sn.searchName LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')))
            """, countQuery = """
            SELECT COUNT(a) FROM Application a JOIN a.owner o
            WHERE (:active IS NULL OR a.active = :active)
              AND (CAST(:search AS string) IS NULL
                   OR search_normalize(a.name) LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')
                   OR o.id IN (SELECT sn.userId FROM UserSearchName sn
                               WHERE sn.searchName LIKE CONCAT('%', search_normalize(CAST(:search AS string)), '%')))
            """)
    Page<AdminRow> findAdminRows(@Param("search") String search, @Param("active") Boolean active,
            Pageable pageable);

    @EntityGraph(attributePaths = "owner")
    Optional<Application> findByIdAndOwner_Id(UUID id, Long ownerId);

    default Application requireOwned(UUID id, Long ownerId) {
        return findByIdAndOwner_Id(id, ownerId).orElseThrow(() -> new ResourceNotFoundException("Application", id));
    }

    @EntityGraph(attributePaths = "owner")
    List<Application> findByOwner_IdOrderByCreatedAtDesc(Long ownerId);

    long countByOwner_IdAndActiveTrue(Long ownerId);

    @Query("""
            SELECT a.id FROM Application a
            WHERE a.active = true
              AND search_normalize(a.name) = search_normalize(CAST(:name AS string))
            """)
    Optional<UUID> findActiveIdByName(@Param("name") String name);
}
