package com.cafedepos.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.cafedepos.entity.OrderHeader;
import com.cafedepos.entity.OrderLine;
import com.cafedepos.entity.Product;
import com.cafedepos.repository.OrderHeaderRepository;
import com.cafedepos.repository.ProductRepository;

/**
 * Siparişler: sipariş alma (JSON API), sipariş panosu (durum, kasada ödeme, teslim),
 * iptal ve gün özeti.
 * Tutarlar her zaman sunucuda, veritabanındaki fiyatlarla hesaplanır.
 *
 * Durum akışı: NEW -> PREPARING -> READY -> DELIVERED   (teslimden önce CANCELLED olabilir)
 * Masa yok: müşteriye sipariş numarası (#OrderId) verilir; sipariş hazır olunca bu numarayla seslenilir,
 * müşteri kasada ödeyip tezgahtan kendisi alır. Hazır sipariş ödenince teslim edilmiş sayılır.
 *
 * Ödeme kasada yapılır: kart işlemini kasadaki POS cihazı yapar, sistem sadece kaydeder.
 * Kasiyer "Kart" (CARD) ya da "Nakit" (CASH) der; ödenmemiş sipariş teslim edilemez.
 */
@Service
public class OrderService {

    public static final String NEW = "NEW";
    public static final String PREPARING = "PREPARING";
    public static final String READY = "READY";
    public static final String DELIVERED = "DELIVERED";
    public static final String CANCELLED = "CANCELLED";
    public static final String PAY_CARD = "CARD";
    public static final String PAY_CASH = "CASH";

    private static final int MAX_LINES = 30;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");
    private static final Locale TR = Locale.forLanguageTag("tr-TR");

    private final OrderHeaderRepository orderRepository;
    private final ProductRepository productRepository;

    public OrderService(OrderHeaderRepository orderRepository, ProductRepository productRepository) {
        this.orderRepository = orderRepository;
        this.productRepository = productRepository;
    }

    // ------------------------------------------------------------------ JSON modelleri

    /** Sipariş API'sine gelen sipariş (JSON gövdesi): ürün satırları. Ödeme kasada alınır. */
    public record OrderRequest(List<Item> items) {
        public record Item(int productId, int quantity, String note) {
        }
    }

    /**
     * Panodaki sipariş. nextLabel: sonraki adım düğmesi (ödenmemiş siparişte teslim yok).
     * paymentMethod: CARD / CASH, ödenmemişse null.
     */
    public record OrderView(int orderId, String status, String statusLabel, String nextLabel,
                            String paymentMethod, boolean paid, BigDecimal total, String time, long minutes,
                            List<LineView> lines) {
    }

    public record LineView(String product, int quantity, BigDecimal unitPrice, String note) {
    }

    /**
     * Panonun üstündeki gün özeti (iptaller hariç). collected: tahsil edilen; awaiting: kasada alınacak ödeme;
     * readyCount: hazır, müşterinin alması beklenen sipariş sayısı.
     */
    public record DaySummary(int orderCount, BigDecimal collected, BigDecimal awaiting, int openCount, int readyCount,
                             int cancelledCount, List<String> topProducts) {
    }

    public static String statusLabel(String status) {
        return switch (status) {
            case NEW -> "Yeni";
            case PREPARING -> "Hazırlanıyor";
            case READY -> "Hazır";
            case DELIVERED -> "Teslim edildi";
            case CANCELLED -> "İptal edildi";
            default -> status;
        };
    }

    /** Panodaki "sonraki adım" düğmesinin yazısı; son durumlarda ve ödenmemiş hazır siparişte null. */
    private static String nextLabel(OrderHeader o) {
        return switch (o.getStatus()) {
            case NEW -> "Hazırlamaya başla";
            case PREPARING -> "Hazırlandı";
            case READY -> o.getPaidDate() != null ? "Teslim edildi" : null;
            default -> null;
        };
    }

    // ------------------------------------------------------------------ sipariş alma (OrderController)

    /** Siparişi kaydeder (ödenmemiş olarak; ödeme kasada alınır). Siparişe kapalı ürün varsa hiçbir şey kaydedilmez. */
    @Transactional
    public OrderHeader placeOrder(OrderRequest request) {
        if (request == null || request.items() == null || request.items().isEmpty()) {
            throw new IllegalArgumentException("Sepet boş.");
        }
        if (request.items().size() > MAX_LINES) {
            throw new IllegalArgumentException("Bir siparişte en fazla " + MAX_LINES + " satır olabilir.");
        }
        Map<Integer, Product> products = new LinkedHashMap<>();   // aynı ürün farklı notlarla birden fazla satırda olabilir
        for (OrderRequest.Item item : request.items()) {
            if (item.quantity() < 1 || item.quantity() > 99) {
                throw new IllegalArgumentException("Adet 1-99 arasında olmalı.");
            }
            if (item.note() != null && item.note().trim().length() > 100) {
                throw new IllegalArgumentException("Not en fazla 100 karakter olabilir.");
            }
            Product p = productRepository.findById(item.productId())
                    .orElseThrow(() -> new IllegalArgumentException("Ürün bulunamadı: " + item.productId()));
            if (!p.isIsActive()) {
                throw new IllegalStateException(p.getProductName() + " şu an sipariş verilemez.");
            }
            products.put(p.getProductId(), p);
        }

        OrderHeader order = new OrderHeader();
        order.setStatus(NEW);
        order.setCreatedDate(LocalDateTime.now());   // PaymentMethod / PaidDate kasada ödenince dolar
        order.setOrderLines(new LinkedHashSet<>());   // satırlar sepetteki sırayla kaydedilsin
        BigDecimal total = BigDecimal.ZERO;
        for (OrderRequest.Item item : request.items()) {
            Product p = products.get(item.productId());
            OrderLine line = new OrderLine();
            line.setOrderHeader(order);
            line.setProduct(p);
            line.setQuantity(item.quantity());
            line.setUnitPrice(p.getPrice());
            String note = item.note() == null ? "" : item.note().trim();
            line.setNote(note.isEmpty() ? null : note);
            order.getOrderLines().add(line);
            total = total.add(p.getPrice().multiply(BigDecimal.valueOf(item.quantity())));
        }
        order.setTotalAmount(total);
        return orderRepository.save(order);   // satırlar cascade ile kaydedilir
    }

    // ------------------------------------------------------------------ sipariş panosu

    /** Panodaki siparişler: bugünün açık siparişleri ve son teslim edilen 8 sipariş. İptaller gösterilmez. */
    @Transactional(readOnly = true)
    public List<OrderView> boardOrders() {
        List<OrderHeader> today = orderRepository.findSince(LocalDate.now().atStartOfDay());
        List<OrderHeader> delivered = today.stream()
                .filter(o -> DELIVERED.equals(o.getStatus()))
                .sorted(Comparator.comparing(OrderService::lastChange).reversed())
                .limit(8).toList();
        List<OrderView> result = new ArrayList<>();
        for (OrderHeader o : today) {
            boolean open = !DELIVERED.equals(o.getStatus()) && !CANCELLED.equals(o.getStatus());
            if (open || delivered.contains(o)) {
                result.add(view(o));
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public DaySummary daySummary() {
        BigDecimal collected = BigDecimal.ZERO, awaiting = BigDecimal.ZERO;
        Map<String, Integer> sold = new LinkedHashMap<>();
        int count = 0, open = 0, ready = 0, cancelled = 0;
        for (OrderHeader o : orderRepository.findSince(LocalDate.now().atStartOfDay())) {
            if (CANCELLED.equals(o.getStatus())) {
                cancelled++;
                continue;
            }
            count++;
            if (o.getPaidDate() != null) {
                collected = collected.add(o.getTotalAmount());
            } else {
                awaiting = awaiting.add(o.getTotalAmount());
            }
            if (READY.equals(o.getStatus())) {
                ready++;
            } else if (!DELIVERED.equals(o.getStatus())) {
                open++;
            }
            for (OrderLine l : o.getOrderLines()) {
                sold.merge(l.getProduct().getProductName(), l.getQuantity(), Integer::sum);
            }
        }
        List<String> top = sold.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
                .limit(3).map(e -> e.getKey() + " (" + e.getValue() + ")").toList();
        return new DaySummary(count, collected, awaiting, open, ready, cancelled, top);
    }

    /** Siparişi bir sonraki duruma geçirir: Yeni -> Hazırlanıyor -> Hazır -> Teslim edildi (ödenmişse; barista teslim edemez). */
    @Transactional
    public String advance(int orderId, boolean canDeliver) {
        OrderHeader order = getOrder(orderId);
        if (READY.equals(order.getStatus()) && !canDeliver) {
            throw new IllegalStateException("#" + orderId + " teslimini kasiyer yapar.");
        }
        if (READY.equals(order.getStatus()) && order.getPaidDate() == null) {
            throw new IllegalStateException("#" + orderId + " ödemesi alınmadı; önce kasada kart ya da nakit ödemeyi alın ("
                    + money(order.getTotalAmount()) + ").");
        }
        String next = switch (order.getStatus()) {
            case NEW -> PREPARING;
            case PREPARING -> READY;
            case READY -> DELIVERED;
            default -> throw new IllegalStateException("#" + orderId + " durumu: " + statusLabel(order.getStatus()) + "; ilerletilemez.");
        };
        order.setStatus(next);
        order.setUpdatedDate(LocalDateTime.now());
        return "#" + orderId + " → " + statusLabel(next);
    }

    /** Kasada ödeme alındı: method CARD (POS cihazıyla kart) ya da CASH (nakit). Ödeme teslimde alınır:
     *  sadece hazır siparişin ödemesi alınır ve sipariş teslim edildi olur. */
    @Transactional
    public String markPaid(int orderId, String method) {
        if (!PAY_CARD.equals(method) && !PAY_CASH.equals(method)) {
            throw new IllegalArgumentException("Ödeme şekli kart ya da nakit olmalı.");
        }
        OrderHeader order = getOrder(orderId);
        if (order.getPaidDate() != null) {
            throw new IllegalStateException("#" + orderId + " ödemesi zaten alınmış.");
        }
        if (CANCELLED.equals(order.getStatus())) {
            throw new IllegalStateException("#" + orderId + " iptal edilmiş.");
        }
        if (!READY.equals(order.getStatus())) {
            throw new IllegalStateException("#" + orderId + " henüz hazır değil; ödeme sipariş hazır olunca, teslimde alınır.");
        }
        order.setPaymentMethod(method);
        order.setPaidDate(LocalDateTime.now());
        order.setStatus(DELIVERED);   // müşteri ödeyip siparişini alır
        order.setUpdatedDate(LocalDateTime.now());
        return "#" + orderId + " ödemesi alındı: " + (PAY_CARD.equals(method) ? "kart" : "nakit")
                + " (" + money(order.getTotalAmount()) + "), teslim edildi.";
    }

    /** İptal: sadece teslim edilmemiş sipariş iptal edilir. Ödeme teslimde alındığı için geri ödeme gerekmez. */
    @Transactional
    public String cancelByCashier(int orderId) {
        OrderHeader order = getOrder(orderId);
        if (DELIVERED.equals(order.getStatus()) || CANCELLED.equals(order.getStatus())) {
            throw new IllegalStateException("#" + orderId + " durumu: " + statusLabel(order.getStatus()) + "; iptal edilemez.");
        }
        order.setStatus(CANCELLED);
        order.setUpdatedDate(LocalDateTime.now());
        return "#" + orderId + " iptal edildi.";
    }

    // ------------------------------------------------------------------ yardımcılar

    private static String money(BigDecimal amount) {
        return String.format(TR, "%,.2f ₺", amount);
    }

    private OrderHeader getOrder(int orderId) {
        return orderRepository.findDetail(orderId)
                .orElseThrow(() -> new IllegalArgumentException("Sipariş bulunamadı."));
    }

    private static LocalDateTime lastChange(OrderHeader o) {
        return o.getUpdatedDate() != null ? o.getUpdatedDate() : o.getCreatedDate();
    }

    static OrderView view(OrderHeader o) {
        List<LineView> lines = o.getOrderLines().stream()
                .sorted(Comparator.comparingInt(OrderLine::getOrderLineId))
                .map(l -> new LineView(l.getProduct().getProductName(), l.getQuantity(), l.getUnitPrice(), l.getNote()))
                .toList();
        return new OrderView(o.getOrderId(), o.getStatus(), statusLabel(o.getStatus()),
                nextLabel(o), o.getPaymentMethod(), o.getPaidDate() != null, o.getTotalAmount(),
                o.getCreatedDate().format(TIME), Duration.between(o.getCreatedDate(), LocalDateTime.now()).toMinutes(), lines);
    }
}
