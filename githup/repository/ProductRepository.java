package com.cafedepos.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import com.cafedepos.entity.Product;

public interface ProductRepository extends JpaRepository<Product, Integer> {

    /** Yönetim listesi: kategori aynı sorguda gelir. */
    @Query("""
            select p from Product p join fetch p.category c
            order by c.sortOrder, c.categoryName, p.productName
            """)
    List<Product> findAllWithCategory();

    Optional<Product> findByProductName(String productName);
}
