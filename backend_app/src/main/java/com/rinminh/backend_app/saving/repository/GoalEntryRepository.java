package com.rinminh.backend_app.saving.repository;

import com.rinminh.backend_app.saving.entity.GoalEntry;
import org.springframework.data.jpa.repository.JpaRepository;
public interface GoalEntryRepository extends JpaRepository<GoalEntry, Long> { }
