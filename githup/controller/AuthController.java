package com.cafedepos.controller;

import java.nio.charset.StandardCharsets;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.validation.BindingResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ModelAttribute;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import com.cafedepos.entity.AppUser;
import com.cafedepos.security.SecurityConfig.CurrentUser;
import com.cafedepos.service.UserService;
import com.cafedepos.service.UserService.Availability;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Giriş, kayıt ve rolüne göre ana sayfa yönlendirmesi.
 * Giriş formunu (POST /login) da bu sınıf karşılar; kontrolü UserService.login yapar.
 */
@Controller
public class AuthController {

    private final UserService userService;
    private final SecurityContextRepository contextRepository = new HttpSessionSecurityContextRepository();

    public AuthController(UserService userService) {
        this.userService = userService;
    }

    /** Kayıt formu. Kurallar sunucuda doğrulanır; app.js aynı kontrollerin bir kısmını anında gösterir. */
    public static class RegisterForm {

        @NotBlank(message = "Kullanıcı adı zorunludur.")
        @Pattern(regexp = UserService.USERNAME_REGEX, message = "3-50 karakter; harf, rakam, nokta ve alt çizgi.")
        private String username;

        @NotBlank(message = "E-posta zorunludur.")
        @Email(message = "Geçerli bir e-posta adresi girin.")
        @Size(max = 150, message = "E-posta en fazla 150 karakter olabilir.")
        private String email;

        @NotBlank(message = "Şifre zorunludur.")
        private String password;

        @NotBlank(message = "Şifre tekrarı zorunludur.")
        private String confirmPassword;

        @AssertTrue(message = "Şifreler eşleşmiyor.")
        public boolean isPasswordConfirmed() {
            return password == null || password.equals(confirmPassword);
        }

        /** BCrypt en fazla 72 byte işler. */
        @AssertTrue(message = "Şifre çok uzun.")
        public boolean isPasswordWithinLimit() {
            return password == null || password.getBytes(StandardCharsets.UTF_8).length <= 72;
        }

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getEmail() { return email; }
        public void setEmail(String email) { this.email = email; }
        public String getPassword() { return password; }
        public void setPassword(String password) { this.password = password; }
        public String getConfirmPassword() { return confirmPassword; }
        public void setConfirmPassword(String confirmPassword) { this.confirmPassword = confirmPassword; }
    }

    @GetMapping("/")
    public String home() {
        return "redirect:/board";
    }

    /** Giriş sayfası. Hatalı girişte loginError mesajını loginSubmit gönderir (flash). */
    @GetMapping("/login")
    public String login(@RequestParam(name = "logout", required = false) String logout, Model model) {
        if (logout != null) {
            model.addAttribute("loginInfo", "Çıkış yaptınız.");
        }
        return "auth/login";
    }

    /**
     * Giriş formu: kontrol UserService.login'de (Controller -> Service -> Repository). Doğruysa kullanıcı
     * Spring Security'nin oturumuna yazılır (sayfa yetkileri, hasRole, buna bakar) ve panoya ya da girişten
     * önce açılmak istenen sayfaya gider; yanlışsa giriş sayfasına hata mesajıyla döner.
     */
    @PostMapping("/login")
    public String loginSubmit(@RequestParam("username") String username, @RequestParam("password") String password,
                              HttpServletRequest request, HttpServletResponse response, RedirectAttributes redirect) {
        AppUser user;
        try {
            user = userService.login(username, password);
        } catch (IllegalStateException ex) {
            redirect.addFlashAttribute("loginError", ex.getMessage());
            return "redirect:/login";
        }
        CurrentUser current = new CurrentUser(user);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(current, null, current.getAuthorities()));
        request.getSession();
        request.changeSessionId();   // girişte oturum kimliği yenilenir (oturum sabitleme saldırısına karşı)
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);   // kullanıcı oturuma yazılır (JSESSIONID)
        return "redirect:/board";
    }

    @GetMapping("/register")
    public String registerForm(Model model) {
        model.addAttribute("form", new RegisterForm());
        return "auth/register";
    }

    @PostMapping("/register")
    public String register(@Valid @ModelAttribute("form") RegisterForm form, BindingResult result) {
        if (!result.hasFieldErrors("username") && !userService.checkUsername(form.getUsername()).available()) {
            result.rejectValue("username", "taken", "Bu kullanıcı adı alınmış.");
        }
        if (!result.hasFieldErrors("email") && !userService.checkEmail(form.getEmail()).available()) {
            result.rejectValue("email", "taken", "Bu e-posta adresiyle kayıtlı bir hesap var.");
        }
        if (result.hasErrors()) {
            return "auth/register";
        }
        try {
            userService.register(form.getUsername(), form.getEmail(), form.getPassword());
        } catch (DataIntegrityViolationException ex) {
            result.reject("duplicate", "Bu kullanıcı adı veya e-posta az önce alındı. Tekrar deneyin.");
            return "auth/register";
        }
        return "redirect:/login";
    }

    /** Yetkisiz erişimde Spring Security buraya yönlendirir; engellenen istek POST da olabilir. */
    @RequestMapping("/403")
    public String forbidden(Model model) {
        model.addAttribute("status", 403);
        return "error";
    }

    // ------------------------------------------------------------------ AJAX (kayıt formu)

    @GetMapping("/api/account/username-available")
    @ResponseBody
    public Availability usernameAvailable(@RequestParam("username") String username) {
        return userService.checkUsername(username);
    }

    @GetMapping("/api/account/email-available")
    @ResponseBody
    public Availability emailAvailable(@RequestParam("email") String email) {
        return userService.checkEmail(email);
    }
}
