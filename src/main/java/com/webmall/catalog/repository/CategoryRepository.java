package com.webmall.catalog.repository;

import com.webmall.catalog.domain.Category;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

/** The category tree is global reference data, so these finders are intentionally not tenant-scoped. */
public interface CategoryRepository extends JpaRepository<Category, Long> {

    List<Category> findAllByOrderByParentIdAscSortOrderAscNameAsc();

    boolean existsByParentId(Long parentId);
}
