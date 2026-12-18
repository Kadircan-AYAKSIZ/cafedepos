package com.cafedepos.controller;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.cafedepos.security.SecurityConfig.CurrentUser;
import com.cafedepos.service.UserService;

/**
 * Personel yönetimi (cdUser tablosu, sadece ADMIN): kullanıcı listesi, onay, rol, aktif/pasif.
 * Giriş ve kayıt AuthController'dadır.
 * Her işlem sonrası sayfaya yönlendirilir (Post/Redirect/Get); hata olursa mesajı flash olarak gösterilir.
 */
@Controller
public class UserController {

    private final UserService userService;

    public UserController(UserService userService) {
        this.userService = userService;
    }

    @GetMapping("/admin/users")
    public String users(Model model) {
        model.addAttribute("staff", userService.listStaff());
        model.addAttribute("pendingCount", userService.countPending());
        model.addAttribute("roles", UserService.STAFF_ROLES);
        return "admin/users";
    }

    @PostMapping("/admin/users/{id}/approve")
    public String approve(@PathVariable("id") int id, @RequestParam("role") String role,
                          RedirectAttributes redirect) {
        return run(redirect, "/admin/users", () -> userService.approve(id, role));
    }

    @PostMapping("/admin/users/{id}/role")
    public String changeRole(@PathVariable("id") int id, @RequestParam("role") String role,
                             @AuthenticationPrincipal CurrentUser admin, RedirectAttributes redirect) {
        return run(redirect, "/admin/users", () -> userService.changeRole(id, role, admin.getUserId()));
    }

    /** Personel hesabını aktif/pasif yapar. */
    @PostMapping("/admin/users/{id}/toggle")
    public String toggleUser(@PathVariable("id") int id, @AuthenticationPrincipal CurrentUser admin,
                             RedirectAttributes redirect) {
        return run(redirect, "/admin/users", () -> userService.toggleActive(id, admin.getUserId()));
    }

    /** DENEME (gösterimden sonra silinecek): adresin başına /admin yazılmazsa ne olur? */
    @GetMapping(value = "/deneme", produces = "text/plain;charset=UTF-8")
    @ResponseBody
    public String deneme(@AuthenticationPrincipal CurrentUser user) {
        return "UserController.deneme çalıştı. Giriş yapan: " + user.getUsername() + " (" + user.getRoleName() + ")";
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
