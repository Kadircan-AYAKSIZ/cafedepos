package com.cafedepos.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.cafedepos.entity.Category;

public interface CategoryRepository extends JpaRepository<Category, Integer> {

    List<Category> findAllByOrderBySortOrderAscCategoryNameAsc();

    boolean existsByCategoryName(String categoryName);

    /** Sıra numarası en büyük kategori (yeni kategori bunun arkasına eklenir). */
    Optional<Category> findTopByOrderBySortOrderDesc();
}
