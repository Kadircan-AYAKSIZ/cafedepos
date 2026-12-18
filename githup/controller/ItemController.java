package com.cafedepos.controller;

import java.math.BigDecimal;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.cafedepos.service.MenuService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * Ürünler (cdItem tablosu): menü sayfası, ürün ekleme/güncelleme, siparişe açma/kapatma.
 * Menü sayfasını Yönetici ve Barista açar; Barista sadece "Sipariş verilebilir" kutusunu kullanır (SecurityConfig).
 * Her işlem sonrası sayfaya yönlendirilir (Post/Redirect/Get); hata olursa mesajı flash olarak gösterilir.
 */
@Controller
public class ItemController {

    private final MenuService menuService;

    public ItemController(MenuService menuService) {
        this.menuService = menuService;
    }

    /** Menü sayfasındaki ürün satırının formu (id boşsa yeni ürün). */
    public static class ProductForm {

        private Integer productId;

        @NotNull(message = "Kategori seçin.")
        private Integer categoryId;

        @NotBlank(message = "Ürün adı zorunludur.")
        @Size(max = 100, message = "Ürün adı en fazla 100 karakter olabilir.")
        private String productName;

        @NotNull(message = "Fiyat zorunludur.")
        @DecimalMin(value = "0.00", message = "Fiyat negatif olamaz.")
        @Digits(integer = 8, fraction = 2, message = "Fiyat en fazla 2 ondalıklı olabilir.")
        private BigDecimal price;

        public Integer getProductId() { return productId; }
        public void setProductId(Integer productId) { this.productId = productId; }
        public Integer getCategoryId() { return categoryId; }
        public void setCategoryId(Integer categoryId) { this.categoryId = categoryId; }
        public String getProductName() { return productName; }
        public void setProductName(String productName) { this.productName = productName; }
        public BigDecimal getPrice() { return price; }
        public void setPrice(BigDecimal price) { this.price = price; }
    }

    @GetMapping("/admin/menu")
    public String menu(Model model) {
        model.addAttribute("categories", menuService.categories());
        model.addAttribute("products", menuService.products());
        return "admin/menu";
    }

    @PostMapping("/admin/products")
    public String saveProduct(@Valid @ModelAttribute ProductForm form, BindingResult result,
                              RedirectAttributes redirect) {
        if (result.hasErrors()) {
            redirect.addFlashAttribute("error", result.getAllErrors().get(0).getDefaultMessage());
            return "redirect:/admin/menu";
        }
        return run(redirect, "/admin/menu", () -> menuService.saveProduct(form.getProductId(), form.getCategoryId(),
                form.getProductName(), form.getPrice()));
    }

    /** "Sipariş verilebilir" kutusu: işaretliyse ürün siparişe açılır, işaret kaldırılınca kapanır. */
    @PostMapping("/admin/products/{id}/available")
    public String available(@PathVariable("id") int id,
                            @RequestParam(name = "available", defaultValue = "false") boolean available,
                            RedirectAttributes redirect) {
        return run(redirect, "/admin/menu", () -> menuService.setAvailable(id, available));
    }

    /** İşlemi çalıştırır; hata olursa mesajı flash olarak taşır ve sayfaya geri yönlendirir. */
    private static String run(RedirectAttributes redirect, String target, Runnable action) {
        try {
            action.run();
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:" + target;
    }
}
