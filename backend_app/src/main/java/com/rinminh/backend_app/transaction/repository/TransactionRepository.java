package com.rinminh.backend_app.transaction.repository;

import com.rinminh.backend_app.transaction.entity.FinancialTransaction;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface TransactionRepository extends JpaRepository<FinancialTransaction, Long> {
    // A scalar projection avoids caching the entity before acquiring wallet locks.
    @Query("select t.walletId from FinancialTransaction t, Wallet w where t.walletId=w.id and w.userId=:owner and t.id=:id and t.deletedAt is null")
    Optional<Long> ownedWalletId(@Param("owner") Long owner, @Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from FinancialTransaction t where t.id=:id and t.deletedAt is null")
    Optional<FinancialTransaction> lockLive(@Param("id") Long id);
}
