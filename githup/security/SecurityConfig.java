package com.cafedepos.security;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.LoginUrlAuthenticationEntryPoint;

import com.cafedepos.entity.AppUser;
import com.cafedepos.service.UserService;

import jakarta.servlet.DispatcherType;

/**
 * Kimlik doğrulama (authentication) ve yetkilendirme (authorization).
 *
 * Roller (Users.Role):
 *   ADMIN    Yönetici  /admin/** + sipariş panosu
 *   CASHIER  Kasiyer   /board/**, /api/board/** (kasada ödeme, teslim, iptal, gün özeti dahil)
 *   BARISTA  Barista   /board/**, /api/board/** ama ödeme ve iptal yok (teslim ve ciro: OrderController)
 *   Menü sayfası ve ürünü siparişe açma / kapatma: Yönetici ve Barista (Barista sadece kutuyu görür)
 * Herkese açık: /login, /register, /api/account/** (kayıt formundaki AJAX kontrolleri), statik dosyalar ve
 * sipariş API'si POST /api/orders (giriş yapılmaz; cevapta sipariş numarası döner).
 * Giriş formunu (POST /login) AuthController karşılar; kullanıcı ve şifre kontrolü UserService.login'dedir.
 */
@Configuration
public class SecurityConfig {

    public static final String ADMIN = "ADMIN";
    public static final String CASHIER = "CASHIER";
    public static final String BARISTA = "BARISTA";

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .authorizeHttpRequests(auth -> auth
                .dispatcherTypeMatchers(DispatcherType.FORWARD, DispatcherType.ERROR).permitAll()
                .requestMatchers("/login", "/register", "/api/account/**", "/error",
                                 "/api/orders",
                                 "/css/**", "/js/**", "/favicon.ico",
                                 "/.well-known/**").permitAll()
                
               
                .requestMatchers("/admin/menu", "/admin/products/*/available").hasAnyRole(ADMIN, BARISTA)
                .requestMatchers("/admin/**").hasRole(ADMIN) /**"Adresi /admin/ ile başlayan bir istek geldiğinde, isteği gönderen kullanıcının ADMIN rolü varsa geçmesine izin ver." */
                .requestMatchers("/api/board/orders/*/pay", "/api/board/orders/*/cancel").hasAnyRole(ADMIN, CASHIER)
                .requestMatchers("/board/**", "/api/board/**").hasAnyRole(ADMIN, CASHIER, BARISTA)
                .anyRequest().authenticated())
            // Sipariş API'si oturum ya da giriş kullanmaz. CSRF koruması oturum
            // çerezine dayanan isteklere karşıdır; bu adreste kapalı, diğer bütün POST'larda açık.
            .csrf(csrf -> csrf.ignoringRequestMatchers("/api/orders"))
            .logout(logout -> logout.logoutSuccessUrl("/login?logout").permitAll())
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint(new LoginUrlAuthenticationEntryPoint("/login"))   // giriş yapmamışsa giriş sayfasına
                .accessDeniedPage("/403"));
        return http.build();
    }

    /**
     * Oturumdaki kullanıcı: Spring Security'nin User sınıfına ekranlarda gereken bilgiler eklenir.
     * Girişte AuthController oluşturup oturuma yazar; controller'larda @AuthenticationPrincipal CurrentUser user ile alınır.
     */
    public static class CurrentUser extends User {

        private static final long serialVersionUID = 1L;

        private final int userId;
        private final String role;

        public CurrentUser(AppUser user) {
            super(user.getUsername(), "",   // şifre oturumda tutulmaz; kontrolü UserService.login yaptı
                  user.getRole() == null ? List.of() : List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole())));
            this.userId = user.getUserId();
            this.role = user.getRole();
        }

        public int getUserId() { return userId; }
        public String getRole() { return role; }

        public String getRoleName() {
            return UserService.roleName(role);
        }
    }
}
