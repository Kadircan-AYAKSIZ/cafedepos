package com.cafedepos.service;

import java.math.BigDecimal;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cafedepos.entity.Category;
import com.cafedepos.entity.Product;
import com.cafedepos.repository.CategoryRepository;
import com.cafedepos.repository.ProductRepository;

/**
 * Menü: ürünler (ad, kategori, fiyat, siparişe açık / kapalı) ve kategoriler (liste, yeni kategori ekleme).
 */
@Service
public class MenuService {

    private final CategoryRepository categoryRepository;
    private final ProductRepository productRepository;

    public MenuService(CategoryRepository categoryRepository, ProductRepository productRepository) {
        this.categoryRepository = categoryRepository;
        this.productRepository = productRepository;
    }

    @Transactional(readOnly = true)
    public List<Category> categories() {
        return categoryRepository.findAllByOrderBySortOrderAscCategoryNameAsc();
    }

    @Transactional(readOnly = true)
    public List<Product> products() {
        return productRepository.findAllWithCategory();
    }

    // ------------------------------------------------------------------ kategoriler

    /** Yeni kategori ekler (cdCategories). Kategori adı tekil olmalı; yeni kategori listenin sonuna eklenir. */
    @Transactional
    public void addCategory(String name) {
        String n = clean(name, 50, "Kategori adı");
        if (categoryRepository.existsByCategoryName(n)) {
            throw new IllegalStateException("\"" + n + "\" adında bir kategori zaten var.");
        }
        // Sıra (SortOrder): en büyük sıra numarasının 10 fazlası; hiç kategori yoksa 10
        int sortOrder = categoryRepository.findTopByOrderBySortOrderDesc()
                .map(last -> last.getSortOrder() + 10)
                .orElse(10);
        Category c = new Category();
        c.setCategoryName(n);
        c.setSortOrder(sortOrder);
        categoryRepository.save(c);
    }

    // ------------------------------------------------------------------ ürünler

    /** id null ise yeni ürün, değilse günceller. */
    @Transactional
    public void saveProduct(Integer id, int categoryId, String name, BigDecimal price) {
        String n = clean(name, 100, "Ürün adı");
        productRepository.findByProductName(n)
                .filter(other -> id == null || other.getProductId() != id)
                .ifPresent(other -> {
                    throw new IllegalStateException("\"" + n + "\" adında bir ürün zaten var.");
                });
        if (price == null || price.signum() < 0 || price.scale() > 2) {
            throw new IllegalArgumentException("Fiyat 0 veya daha büyük, en fazla 2 ondalıklı olmalı.");
        }
        Product p;
        if (id == null) {
            p = new Product();
            p.setIsActive(true);
        } else {
            p = getProduct(id);
        }
        p.setCategory(getCategory(categoryId));
        p.setProductName(n);
        p.setPrice(price);
        productRepository.save(p);
    }

    /** Ürünü siparişe açar ya da kapatır (Products.IsActive); kapalı ürüne sipariş verilemez. */
    @Transactional
    public void setAvailable(int productId, boolean available) {
        Product p = getProduct(productId);
        p.setIsActive(available);
    }

    // ------------------------------------------------------------------ yardımcılar

    private static String clean(String value, int max, String label) {
        String v = value == null ? "" : value.trim();
        if (v.isEmpty()) {
            throw new IllegalArgumentException(label + " boş olamaz.");
        }
        if (v.length() > max) {
            throw new IllegalArgumentException(label + " en fazla " + max + " karakter olabilir.");
        }
        return v;
    }

    private Category getCategory(int id) {
        return categoryRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Kategori bulunamadı."));
    }

    private Product getProduct(int id) {
        return productRepository.findById(id).orElseThrow(() -> new IllegalArgumentException("Ürün bulunamadı."));
    }
}
