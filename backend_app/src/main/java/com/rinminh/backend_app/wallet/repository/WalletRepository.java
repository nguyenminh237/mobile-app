package com.rinminh.backend_app.wallet.repository;

import com.rinminh.backend_app.wallet.entity.Wallet;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface WalletRepository extends JpaRepository<Wallet, Long> {
    boolean existsByUserId(Long userId);
    Optional<Wallet> findByIdAndUserId(Long id, Long userId);
    List<Wallet> findByUserIdAndIdIn(Long userId, java.util.Collection<Long> ids);
    boolean existsByUserIdAndName(Long userId, String name);
    boolean existsByUserIdAndNameAndIdNot(Long userId, String name, Long id);

    @Query("select w from Wallet w where w.userId = :owner and (:closed = true or w.closedAt is null) order by w.id")
    List<Wallet> listOwned(@Param("owner") Long owner, @Param("closed") boolean includeClosed);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select w from Wallet w where w.id = :id and w.userId = :owner")
    Optional<Wallet> lockOwned(@Param("id") Long id, @Param("owner") Long owner);
}
