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

    /** Menü sayfasındaki ürün satırının formu (yeni ürün ve güncelleme için ortak). */
    public static class ProductForm {

        @NotNull(message = "Kategori seçin.")
        private Integer categoryId;

        @NotBlank(message = "Ürün adı zorunludur.")
        @Size(max = 100, message = "Ürün adı en fazla 100 karakter olabilir.")
        private String productName;

        @NotNull(message = "Fiyat zorunludur.")
        @DecimalMin(value = "0.00", message = "Fiyat negatif olamaz.")
        @Digits(integer = 8, fraction = 2, message = "Fiyat en fazla 2 ondalıklı olabilir.")
        private BigDecimal price;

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

    /** Yeni ürün: menüdeki ilk satırın "Ekle" düğmesi. */
    @PostMapping("/admin/products/add")
    public String addProduct(@Valid @ModelAttribute ProductForm form, BindingResult result,
                             RedirectAttributes redirect) {
        if (result.hasErrors()) {
            redirect.addFlashAttribute("error", result.getAllErrors().get(0).getDefaultMessage());
            return "redirect:/admin/menu";
        }
        try {
            menuService.addProduct(form.getCategoryId(), form.getProductName(), form.getPrice());
        } catch (IllegalArgumentException | IllegalStateException ex) {
            // Servisin bulduğu hata (ör. aynı adda ürün var): mesaj menü sayfasında gösterilir
            redirect.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/menu";
    }

    /** Ürün güncelleme: ürün satırındaki ✓ düğmesi; ürün numarası adresten gelir. */
    @PostMapping("/admin/products/{id}/update")
    public String updateProduct(@PathVariable("id") int id, @Valid @ModelAttribute ProductForm form,
                                BindingResult result, RedirectAttributes redirect) {
        if (result.hasErrors()) {
            redirect.addFlashAttribute("error", result.getAllErrors().get(0).getDefaultMessage());
            return "redirect:/admin/menu";
        }
        try {
            menuService.updateProduct(id, form.getCategoryId(), form.getProductName(), form.getPrice());
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/menu";
    }

    /** "Sipariş verilebilir" kutusu: işaretliyse ürün siparişe açılır, işaret kaldırılınca kapanır. */
    @PostMapping("/admin/products/{id}/available")
    public String available(@PathVariable("id") int id,
                            @RequestParam(name = "available", defaultValue = "false") boolean available,
                            RedirectAttributes redirect) {
        try {
            menuService.setAvailable(id, available);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/menu";
    }
}
