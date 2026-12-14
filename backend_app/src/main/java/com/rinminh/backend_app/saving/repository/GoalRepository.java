package com.rinminh.backend_app.saving.repository;

import com.rinminh.backend_app.saving.entity.SavingsGoal;
import jakarta.persistence.LockModeType;
import java.util.*;
import org.springframework.data.jpa.repository.*;
import org.springframework.data.repository.query.Param;

public interface GoalRepository extends JpaRepository<SavingsGoal, Long> {
    @Query("select g.walletId from SavingsGoal g where g.id=:id and g.userId=:owner")
    Optional<Long> ownedWalletId(@Param("owner") Long owner, @Param("id") Long id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select g from SavingsGoal g where g.id=:id and g.userId=:owner")
    Optional<SavingsGoal> lockOwned(@Param("owner") Long owner, @Param("id") Long id);

    @Query("select g from SavingsGoal g where g.userId=:owner and (:includeArchived=true or g.archivedAt is null) order by g.deadline, g.id")
    List<SavingsGoal> listOwned(@Param("owner") Long owner, @Param("includeArchived") boolean includeArchived);

    Optional<SavingsGoal> findByIdAndUserId(Long id, Long userId);
}
