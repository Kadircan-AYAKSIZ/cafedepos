package com.cafedepos.repository;

import java.util.List;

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

    /** Bu adda ürün var mı? (yeni ürün eklerken) */
    boolean existsByProductName(String productName);

    /** Bu ad, verilen ürün dışında başka bir üründe var mı? (ürün güncellerken) */
    boolean existsByProductNameAndProductIdNot(String productName, int productId);
}
