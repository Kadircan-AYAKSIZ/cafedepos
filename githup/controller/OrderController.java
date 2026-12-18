package com.cafedepos.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

import com.cafedepos.entity.OrderHeader;
import com.cafedepos.security.SecurityConfig;
import com.cafedepos.service.OrderService;
import com.cafedepos.service.OrderService.OrderRequest;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Siparişler (trOrderHeader ve satırları trOrderLine).
 *
 * Sipariş alma: POST /api/orders (JSON, giriş gerekmez). Sipariş panoya düşer, cevapta sipariş numarası döner.
 *   Örnek: { "items": [ { "productId": 1, "quantity": 2, "note": "şekersiz" } ] }
 *   Masa yok; müşteri siparişini numarasıyla tezgahtan alır, ödeme kasada alınır.
 *
 * Sipariş panosu: /board sayfası bir kez açılır, siparişler ve gün özeti AJAX ile birkaç saniyede bir yenilenir.
 *   /board ve /api/board/** Yönetici, Kasiyer ve Baristaya açık; ödeme ve iptal sadece Yönetici ve Kasiyere (SecurityConfig).
 *   Barista ciroyu (gün özeti) görmez ve teslim edemez.
 */
@Controller
public class OrderController {

    private final OrderService orderService;

    public OrderController(OrderService orderService) {
        this.orderService = orderService;
    }

    // ------------------------------------------------------------------ sipariş alma

    /** Siparişi kaydeder; cevapta sipariş numarası ve tutar döner. */
    @PostMapping("/api/orders")
    @ResponseBody
    public Map<String, Object> placeOrder(@RequestBody OrderRequest request) {
        OrderHeader order = orderService.placeOrder(request);
        return Map.of("orderId", order.getOrderId(), "total", order.getTotalAmount(),
                "message", "Sipariş alındı. Sipariş no " + order.getOrderId()
                        + "; hazır olunca bu numarayla çağrılırsınız, ödeme kasada alınır.");
    }

    // ------------------------------------------------------------------ sipariş panosu

    @GetMapping("/board")
    public String board() {
        return "board";
    }

    @GetMapping("/api/board/orders")
    @ResponseBody
    public Map<String, Object> orders(HttpServletRequest request) {
        return request.isUserInRole(SecurityConfig.BARISTA) ? Map.of("orders", orderService.boardOrders())
                : Map.of("orders", orderService.boardOrders(), "summary", orderService.daySummary());
    }

    /** Siparişi bir sonraki duruma geçirir (Yeni -> Hazırlanıyor -> Hazır -> Teslim edildi). */
    @PostMapping("/api/board/orders/{id}/advance")
    @ResponseBody
    public Map<String, String> advance(@PathVariable("id") int orderId, HttpServletRequest request) {
        return Map.of("message", orderService.advance(orderId, !request.isUserInRole(SecurityConfig.BARISTA)));
    }

    /** Kasada ödeme alındı: method=CARD (kart, POS cihazıyla) ya da CASH (nakit). Teslimden önce gerekir. */
    @PostMapping("/api/board/orders/{id}/pay")
    @ResponseBody
    public Map<String, String> pay(@PathVariable("id") int orderId, @RequestParam("method") String method) {
        return Map.of("message", orderService.markPaid(orderId, method));
    }

    /** İptal: teslim edilmemiş siparişler iptal edilir. */
    @PostMapping("/api/board/orders/{id}/cancel")
    @ResponseBody
    public Map<String, String> cancel(@PathVariable("id") int orderId) {
        return Map.of("message", orderService.cancelByCashier(orderId));
    }

    /** Hatalar (sepet boş, ürün siparişe kapalı, ödenmemiş sipariş teslim...) JSON olarak döner. */
    @ExceptionHandler({IllegalArgumentException.class, IllegalStateException.class})
    public ResponseEntity<Map<String, String>> error(RuntimeException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
    }
}
