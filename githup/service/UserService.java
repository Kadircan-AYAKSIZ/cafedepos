package com.cafedepos.service;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cafedepos.config.RequestTrace;
import com.cafedepos.entity.AppUser;
import com.cafedepos.repository.AppUserRepository;

/**
 * Kullanıcı işlemleri: giriş, kayıt, onay, rol, pasife alma.
 * Kullanıcı durumları: PENDING (onay bekliyor), ACTIVE, PASSIVE.
 */
@Service
public class UserService {

    public static final String PENDING = "PENDING";
    public static final String ACTIVE = "ACTIVE";
    public static final String PASSIVE = "PASSIVE";

    /** Personele atanabilen roller. */
    public static final List<String> STAFF_ROLES = List.of("ADMIN", "CASHIER", "BARISTA");

    public static final String USERNAME_REGEX = "^[A-Za-z0-9._]{3,50}$";
    private static final Pattern USERNAME = Pattern.compile(USERNAME_REGEX);
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");

    private final AppUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public UserService(AppUserRepository userRepository, PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
    }

    public static String roleName(String role) {
        if (role == null) {
            return "Rol yok";
        }
        return switch (role) {
            case "ADMIN" -> "Yönetici";
            case "CASHIER" -> "Kasiyer";
            case "BARISTA" -> "Barista";
            default -> role;
        };
    }

    /** Kullanıcı adları küçük harfle saklanır. Locale.ROOT: Türkçe sistemde "I" -> "ı" olmasın. */
    public static String normalize(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    // ----------------------------------------------------------------------------------------------------------------------- kayıt

    /** Kayıt formundaki AJAX kontrolü: { available, message }. */
    @Transactional(readOnly = true)
    public Availability checkUsername(String username) {
        if (username == null || !USERNAME.matcher(username.trim()).matches()) {
            return new Availability(false, "3-50 karakter; harf, rakam, nokta ve alt çizgi.");
        }
        boolean free = !userRepository.existsByUsername(normalize(username));
        return new Availability(free, free ? "Kullanıcı adı uygun." : "Bu kullanıcı adı alınmış.");
    }

    @Transactional(readOnly = true)
    public Availability checkEmail(String email) {
        if (email == null || email.trim().length() > 150 || !EMAIL.matcher(email.trim()).matches()) {
            return new Availability(false, "Geçerli bir e-posta adresi girin.");
        }
        boolean free = !userRepository.existsByEmail(normalize(email));
        return new Availability(free, free ? "E-posta uygun." : "Bu e-posta adresiyle kayıtlı bir hesap var.");
    }

    public record Availability(boolean available, String message) {
    }

    /** Yeni kullanıcı rolsüz ve PENDING açılır; yönetici onaylayana kadar giriş yapamaz. */
    @Transactional
    public void register(String username, String email, String password) {
        AppUser user = new AppUser();
        user.setUsername(normalize(username));
        user.setEmail(normalize(email));
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setStatus(PENDING);
        user.setCreatedDate(LocalDateTime.now());
        userRepository.save(user);
    }

    /**
     * Giriş kontrolü (AuthController.loginSubmit çağırır): kullanıcıyı veritabanında bulur, şifreyi BCrypt ile
     * karşılaştırır, sonra hesap durumuna bakar. Önce şifre: yanlış şifrede hesabın durumu (var olduğu) belli olmaz.
     * RequestTrace.step satırları her kararı Console'daki istek izi satırına ekler.
     */
    @Transactional
    public AppUser login(String username, String password) {
        AppUser user = userRepository.findByUsername(normalize(username)).orElse(null); 
        /****orElse(null) şu demek; username datada bulunamazsa boş cevap gelecek, boş gelirse null ver demek */
        if (user == null) {
            RequestTrace.step("kullanıcı: bulunamadı");
            throw new IllegalStateException("Kullanıcı adı veya şifre hatalı.");
        }
        RequestTrace.step("kullanıcı: bulundu (" + user.getUsername() + ")");
        if (!passwordEncoder.matches(password, user.getPasswordHash())) {
            RequestTrace.step("şifre: YANLIŞ");
            throw new IllegalStateException("Kullanıcı adı veya şifre hatalı.");
        }
        RequestTrace.step("şifre: doğru");
        RequestTrace.step("durum: " + user.getStatus());
        if (PENDING.equals(user.getStatus())) {
            throw new IllegalStateException("Hesabınız yönetici onayı bekliyor.");
        }
        if (PASSIVE.equals(user.getStatus())) {
            throw new IllegalStateException("Hesabınız pasife alınmış. Yöneticinizle görüşün.");
        }
        return user;
    }

    // ------------------------------------------------------------------ -----------------------------------------------------personel

    @Transactional(readOnly = true)
    public List<AppUser> listStaff() {
        return userRepository.findStaff();
    }

    @Transactional(readOnly = true)
    public long countPending() {
        return userRepository.countByStatus(PENDING);
    }

    @Transactional
    public void approve(int userId, String role) {
        AppUser user = getUser(userId);
        if (!PENDING.equals(user.getStatus())) {
            throw new IllegalStateException(user.getUsername() + " onay bekleyen bir kullanıcı değil.");
        }
        user.setRole(staffRole(role));
        user.setStatus(ACTIVE);
        user.setApprovedDate(LocalDateTime.now());
    }

    @Transactional
    public void changeRole(int userId, String role, int adminId) {
        if (userId == adminId) {
            throw new IllegalStateException("Kendi rolünüzü değiştiremezsiniz.");
        }
        AppUser user = getUser(userId);
        user.setRole(staffRole(role));
    }

    /** Aktif <-> pasif. Pasif kullanıcı giriş yapamaz. */
    @Transactional
    public void toggleActive(int userId, int adminId) {
        if (userId == adminId) {
            throw new IllegalStateException("Kendi hesabınızı pasife alamazsınız.");
        }
        AppUser user = getUser(userId);
        if (ACTIVE.equals(user.getStatus())) {
            user.setStatus(PASSIVE);
            return;
        }
        if (user.getRole() == null) {
            throw new IllegalStateException(user.getUsername() + " için önce onay verip rol atayın.");
        }
        user.setStatus(ACTIVE);
    }

    private static String staffRole(String role) {
        if (role == null || !STAFF_ROLES.contains(role)) {
            throw new IllegalArgumentException("Geçersiz rol.");
        }
        return role;
    }

    private AppUser getUser(int userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("Kullanıcı bulunamadı."));
    }
}
