package com.accsaber.backend.repository.item;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.accsaber.backend.model.entity.item.RedeemCodeRedemption;

public interface RedeemCodeRedemptionRepository
        extends JpaRepository<RedeemCodeRedemption, RedeemCodeRedemption.Key> {

    interface CodeCount {

        UUID getCodeId();

        long getRedemptions();
    }

    long countByRedeemCodeId(UUID redeemCodeId);

    @Query("""
            SELECT r.redeemCodeId AS codeId, COUNT(r) AS redemptions FROM RedeemCodeRedemption r
            GROUP BY r.redeemCodeId
            """)
    List<CodeCount> countPerCode();

    @EntityGraph(attributePaths = "user")
    Page<RedeemCodeRedemption> findByRedeemCodeId(UUID redeemCodeId, Pageable pageable);

    @Modifying
    @Query(value = """
            INSERT INTO redeem_code_redemptions (user_id, redeem_code_id)
            VALUES (:userId, :codeId)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int claim(@Param("userId") Long userId, @Param("codeId") UUID codeId);
}
