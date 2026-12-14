package com.rinminh.backend_app.transfer.repository;

import com.rinminh.backend_app.transfer.entity.Transfer;
import org.springframework.data.jpa.repository.JpaRepository;

public interface TransferRepository extends JpaRepository<Transfer, Long> { }
