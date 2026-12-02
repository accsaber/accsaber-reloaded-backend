package com.accsaber.backend.repository.application;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.model.entity.application.ApplicationGrant;
import com.accsaber.backend.model.entity.application.ApplicationGrantId;

public interface ApplicationGrantRepository extends JpaRepository<ApplicationGrant, ApplicationGrantId> {

    long countByApplication_Id(UUID applicationId);

    @Query(value = "SELECT g FROM ApplicationGrant g JOIN FETCH g.user WHERE g.application.id = :applicationId",
            countQuery = "SELECT COUNT(g) FROM ApplicationGrant g WHERE g.application.id = :applicationId")
    Page<ApplicationGrant> findPlayers(@Param("applicationId") UUID applicationId, Pageable pageable);

    @Query("""
            SELECT g FROM ApplicationGrant g
            JOIN FETCH g.application a
            JOIN FETCH a.owner
            WHERE g.user.id = :userId AND a.active = true
            ORDER BY g.createdAt DESC
            """)
    List<ApplicationGrant> findAuthorized(@Param("userId") Long userId);

    @Modifying
    @Query("DELETE FROM ApplicationGrant g WHERE g.application.id = :applicationId AND g.user.id = :userId")
    int deleteGrant(@Param("applicationId") UUID applicationId, @Param("userId") Long userId);

    @Modifying
    @Query("DELETE FROM ApplicationGrant g WHERE g.application.id = :applicationId")
    int deleteByApplication(@Param("applicationId") UUID applicationId);
}
