package com.cafedepos.config;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.aspectj.lang.reflect.MethodSignature;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * İstek izi: her istek bitince Console'a tek satır yazar. Satırda isteğin geçtiği bizim sınıflarımız
 * (controller -> service -> repository) çağrı sırasıyla, kodun içinden eklenen adımlar (RequestTrace.step)
 * ve sonuç (HTTP durum kodu, yönlendirme adresi, süre) bulunur. Örnek:
 *   POST /login → AuthController.loginSubmit → UserService.login → AppUserRepository.findByUsername
 *     → kullanıcı: bulundu (admin) → şifre: doğru → durum: ACTIVE → sonuç: 302 /board [38 ms]
 *
 * İki parçası var:
 *   1) Filtre (doFilterInternal): isteğin başında boş bir adım listesi açar, istek bitince satırı yazar.
 *   2) AOP (around): controller, service ve repository metotları çağrıldıkça adı listeye ekler.
 * Şifre ve parametre değerleri yazılmaz. Statik dosyalar (/css, /js) yazılmaz.
 * Tekrar: JavaScript'in arka planda attığı aynı GET isteği (örn. 5 sn'de bir pano yenilemesi) bir kez yazılır,
 * sonraki aynıları sayılır; bir sonraki işlemde (sayfa açma, POST) kaç kez tekrarlandığı yazılır.
 */
@Aspect
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)   // filtre Spring Security'den önce çalışsın: güvenlikte kalan istekler de yazılsın
public class RequestTrace extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(RequestTrace.class);

    /** O an işlenen isteğin adımları. Her istek kendi thread'inde çalıştığı için thread'e bağlı tutulur. */
    private static final ThreadLocal<List<String>> STEPS = new ThreadLocal<>();
    private static final ThreadLocal<Throwable> LAST_ERROR = new ThreadLocal<>();

    /** Son işlemden beri yazılmış AJAX GET satırları ve her birinin kaç kez daha aynen tekrarlandığı. */
    private static final Map<String, Integer> REPEATS = new LinkedHashMap<>();

    /** Kodun içinden adım ekler, örn. RequestTrace.step("şifre: doğru"). İstek dışında çağrılırsa bir şey yapmaz. */
    public static void step(String text) {
        List<String> steps = STEPS.get();
        if (steps != null) {
            steps.add(text);
        }
    }

    // ------------------------------------------------------------------ 1) isteğin başı ve sonu (filtre)

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        return path.startsWith("/css/") || path.startsWith("/js/") || path.startsWith("/.well-known/")
                || path.equals("/favicon.ico");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        List<String> steps = new ArrayList<>();
        STEPS.set(steps);
        long start = System.nanoTime();
        boolean failed = false;
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException ex) {
            failed = true;   // yakalanmamış hata: Spring Boot hata sayfasına gider, durum 500 olur
            throw ex;
        } finally {
            STEPS.remove();
            LAST_ERROR.remove();
            int status = failed ? 500 : response.getStatus();
            // jQuery, arka planda attığı isteklere bu başlığı ekler (pano yenilemesi, kayıt formu kontrolleri)
            boolean ajaxGet = "GET".equals(request.getMethod())
                    && "XMLHttpRequest".equals(request.getHeader("X-Requested-With"));
            print(line(request, response, status, steps), (System.nanoTime() - start) / 1_000_000, ajaxGet);
        }
    }

    /**
     * Satırı yazar. Aynı AJAX GET satırı son işlemden beri zaten yazıldıysa yazmaz, sayar.
     * Başka bir istek (sayfa açma, POST) gelince önce tekrar sayıları yazılır, sayaç sıfırlanır.
     * synchronized: istekler aynı anda farklı thread'lerde biter; sayaç karışmasın.
     */
    private static synchronized void print(String line, long ms, boolean ajaxGet) {
        if (ajaxGet && REPEATS.containsKey(line)) {
            REPEATS.merge(line, 1, Integer::sum);
            return;
        }
        if (!ajaxGet) {
            REPEATS.forEach((repeated, count) -> {
                if (count > 0) {
                    log.info("↑ {}: {} kez daha aynen tekrarlandı", repeated.substring(0, repeated.indexOf(" → ")), count);
                }
            });
            REPEATS.clear();
        } else {
            REPEATS.put(line, 0);
        }
        log.info("{} [{} ms]", line, ms);
    }

    private static String line(HttpServletRequest request, HttpServletResponse response, int status,
                               List<String> steps) {
        StringBuilder sb = new StringBuilder(request.getMethod()).append(' ').append(request.getRequestURI());
        if (request.getQueryString() != null) {
            sb.append('?').append(request.getQueryString());
        }
        if (steps.isEmpty()) {
            sb.append(" → controller'a ulaşmadı (Spring Security ya da Spring karşıladı)");
        }
        for (String s : steps) {
            sb.append(" → ").append(s);
        }
        sb.append(" → sonuç: ").append(status);
        String location = response.getHeader("Location");   // yönlendirmede gidilecek adres
        if (location != null) {
            sb.append(' ').append(location);
        }
        return sb.toString();   // süre print'te eklenir: tekrar karşılaştırmasında süre farkı sayılmasın
    }

    // ------------------------------------------------------------------ 2) bizim metotlarımız (AOP)

    /** controller ve service paketlerindeki her metot ile Spring Data depolarının (repository) metotları. */
    @Around("within(com.cafedepos.controller..*) || within(com.cafedepos.service..*)"
            + " || execution(* org.springframework.data.repository.Repository+.*(..))")
    public Object around(ProceedingJoinPoint jp) throws Throwable {
        boolean errorHandler = ((MethodSignature) jp.getSignature()).getMethod().isAnnotationPresent(ExceptionHandler.class);
        if (STEPS.get() == null || errorHandler) {
            return jp.proceed();   // istek dışı çağrı (uygulama açılışı) ya da hatayı JSON'a çeviren metot: yazılmaz
        }
        step(typeName(jp) + "." + jp.getSignature().getName());
        try {
            return jp.proceed();
        } catch (Throwable ex) {
            if (LAST_ERROR.get() != ex) {   // aynı hata üst metotlardan geçerken bir kez yazılsın
                LAST_ERROR.set(ex);
                step("hata: " + ex.getMessage());
            }
            throw ex;
        }
    }

    /** Sınıfın kısa adı. Spring Data depoları proxy olduğu için bizim arayüzümüzün adı (örn. AppUserRepository) alınır. */
    private static String typeName(ProceedingJoinPoint jp) {
        for (Object o : new Object[] { jp.getThis(), jp.getTarget() }) {
            for (Class<?> type : o.getClass().getInterfaces()) {
                if (type.getName().startsWith("com.cafedepos.")) {
                    return type.getSimpleName();
                }
            }
        }
        return AopUtils.getTargetClass(jp.getTarget()).getSimpleName();
    }
}
