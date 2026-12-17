package com.rinminh.backend_app.category.repository;

import com.rinminh.backend_app.category.entity.Category;
import com.rinminh.backend_app.category.enums.CategoryType;
import java.util.List;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

public interface CategoryRepository extends Repository<Category, String> {
    java.util.Optional<Category> findById(String code);
    @Query("select c from Category c where (:includeInactive = true or c.active = true) and (:type is null or c.type = :type) order by c.type, c.displayOrder, c.code")
    List<Category> list(@Param("type") CategoryType type, @Param("includeInactive") boolean includeInactive);
}
