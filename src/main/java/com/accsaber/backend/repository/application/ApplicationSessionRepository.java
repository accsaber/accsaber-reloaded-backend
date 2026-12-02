package com.accsaber.backend.repository.application;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.model.entity.application.ApplicationSession;

import jakarta.persistence.LockModeType;

public interface ApplicationSessionRepository extends JpaRepository<ApplicationSession, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT s FROM ApplicationSession s WHERE s.refreshTokenHash = :hash")
    Optional<ApplicationSession> findByRefreshTokenHashForUpdate(@Param("hash") String hash);

    @Modifying
    @Query("DELETE FROM ApplicationSession s WHERE s.refreshTokenExpiresAt < :now")
    int deleteExpired(@Param("now") Instant now);
}
