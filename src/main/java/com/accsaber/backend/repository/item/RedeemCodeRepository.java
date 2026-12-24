package com.accsaber.backend.repository.item;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.exception.ResourceNotFoundException;
import com.accsaber.backend.model.entity.item.RedeemCode;

import jakarta.persistence.LockModeType;

public interface RedeemCodeRepository extends JpaRepository<RedeemCode, UUID> {

    boolean existsByCode(String code);

    @EntityGraph(attributePaths = "rewards")
    Optional<RedeemCode> findByCodeAndActiveTrue(String code);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM RedeemCode c WHERE c.id = :id")
    Optional<RedeemCode> findByIdForUpdate(@Param("id") UUID id);

    default RedeemCode requireForUpdate(UUID id) {
        return findByIdForUpdate(id).orElseThrow(() -> new ResourceNotFoundException("Redeem code", id));
    }

    @Query("""
            SELECT c FROM RedeemCode c
            LEFT JOIN FETCH c.rewards r LEFT JOIN FETCH r.item i LEFT JOIN FETCH i.type
            ORDER BY c.createdAt DESC
            """)
    List<RedeemCode> findAllWithRewards();
}
