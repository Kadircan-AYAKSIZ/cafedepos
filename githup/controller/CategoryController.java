package com.cafedepos.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.cafedepos.service.MenuService;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Kategoriler (cdCategories tablosu): kategori listesi ve yeni kategori ekleme.
 * Adres /admin/ ile başladığı için sayfayı yalnızca Yönetici açar (SecurityConfig).
 * Eklenen kategori Menü sayfasındaki "Kategori" listesinde hemen görünür.
 */
@Controller
public class CategoryController {

    private final MenuService menuService;

    public CategoryController(MenuService menuService) {
        this.menuService = menuService;
    }

    /** Kategoriler sayfasındaki yeni kategori formu. */
    public static class CategoryForm {

        @NotBlank(message = "Kategori adı zorunludur.")
        @Size(max = 50, message = "Kategori adı en fazla 50 karakter olabilir.")
        private String categoryName;

        public String getCategoryName() { return categoryName; }
        public void setCategoryName(String categoryName) { this.categoryName = categoryName; }
    }

    @GetMapping("/admin/categories")
    public String categories(Model model) {
        model.addAttribute("categories", menuService.categories());
        return "admin/categories";
    }

    @PostMapping("/admin/categories")
    public String addCategory(@Valid @ModelAttribute CategoryForm form, BindingResult result,
                              RedirectAttributes redirect) {
        if (result.hasErrors()) {
            redirect.addFlashAttribute("error", result.getAllErrors().get(0).getDefaultMessage());
            return "redirect:/admin/categories";
        }
        try {
            menuService.addCategory(form.getCategoryName());
        } catch (IllegalArgumentException | IllegalStateException ex) {
            redirect.addFlashAttribute("error", ex.getMessage());
        }
        return "redirect:/admin/categories";
    }
}
