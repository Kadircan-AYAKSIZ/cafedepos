/*
 * CafeDePos istemci tarafı
 *   1) Ortak (jQuery): onay soruları, aktif menü, AJAX isteklerinde CSRF
 *   2) Kayıt formu (jQuery + AJAX): kullanıcı adı / e-posta anında kontrol
 *   3) Sipariş panosu (jQuery + AJAX): siparişleri yenileme, durum / teslim / iptal, kasada ödeme penceresi (POS)
 * Her bölüm sadece kendi sayfasındaki elemanlar varsa çalışır.
 */

var money = new Intl.NumberFormat('tr-TR', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

function formatMoney(value) {
    return money.format(value) + ' ₺';
}

// Spring Security CSRF: POST isteklerinde token başlıkta gönderilir (layout.html'deki meta etiketlerinden)
var csrf = {
    header: document.querySelector('meta[name="_csrf_header"]')?.content,
    token: document.querySelector('meta[name="_csrf"]')?.content
};


/* ===================================================================== 1) ORTAK */
$(function () {
    // data-confirm özelliği olan formlar gönderilmeden önce onay ister
    $(document).on('submit', 'form[data-confirm]', function (e) {
        if (!window.confirm($(this).data('confirm'))) {
            e.preventDefault();
        }
    });

    // Menüde bulunulan sayfayı işaretle
    $('.cd-navbar .nav-link').each(function () {
        if (location.pathname.indexOf($(this).attr('href')) === 0) {
            $(this).addClass('active');
        }
    });

    // jQuery AJAX POST isteklerine CSRF başlığı eklensin
    $.ajaxSetup({
        beforeSend: function (xhr, settings) {
            if (!/^(GET|HEAD)$/i.test(settings.type) && csrf.token) {
                xhr.setRequestHeader(csrf.header, csrf.token);
            }
        }
    });
});


/* ===================================================================== 2) KAYIT FORMU */
$(function () {
    function debounce(fn, wait) {
        var timer;
        return function () {
            var self = this, args = arguments;
            clearTimeout(timer);
            timer = setTimeout(function () { fn.apply(self, args); }, wait);
        };
    }

    function setFeedback($input, ok, message) {
        $input.siblings('.invalid-feedback').hide();
        $input.toggleClass('is-valid', ok).toggleClass('is-invalid', !ok);
        $input.siblings('.cd-ajax-feedback').text(message).toggleClass('text-success', ok).toggleClass('text-danger', !ok);
    }

    // Kullanıcı adı ve e-posta: yazmayı bıraktıktan 400 ms sonra sunucuya sorulur
    $('input[data-check-url]').each(function () {
        var $input = $(this), lastValue = null;
        $input.on('input blur', debounce(function () {
            var value = $.trim($input.val());
            if (value === lastValue) {
                return;
            }
            lastValue = value;
            if (value === '') {
                $input.removeClass('is-valid is-invalid');
                $input.siblings('.cd-ajax-feedback').text('');
                return;
            }
            var params = {};
            params[$input.data('param')] = value;
            $.getJSON($input.data('check-url'), params).done(function (res) {
                if ($.trim($input.val()) === value) {   // cevap gelene kadar yazı değişmediyse
                    setFeedback($input, res.available, res.message);
                }
            });
        }, 400));
    });

    // Şifre tekrarı tarayıcıda karşılaştırılır
    var $password = $('#password'), $confirm = $('#confirmPassword'), $match = $('#passwordMatch');
    if ($confirm.length) {
        $password.add($confirm).on('input', function () {
            if ($confirm.val() === '') {
                $confirm.removeClass('is-valid is-invalid');
                $match.text('');
                return;
            }
            var same = $password.val() === $confirm.val();
            setFeedback($confirm, same, same ? 'Şifreler eşleşiyor.' : 'Şifreler eşleşmiyor.');
        });
    }
});


/* ===================================================================== 3) SİPARİŞ PANOSU (jQuery) */
$(function () {
    var $board = $('#board');
    if (!$board.length) {
        return;
    }
    var api = $board.data('api');
    var actionBase = $board.data('action');
    var known = null;   // daha önce görülen sipariş numaraları (yeni gelenleri vurgulamak için)
    var byId = {};      // sipariş no -> sipariş (ödeme penceresi için)

    function message(text, isError) {
        $board.find('.cd-board-msg').remove();   // önceki mesajın yerine
        var $alert = $('<div class="alert alert-dismissible fade show cd-flash cd-board-msg">')
            .addClass(isError ? 'alert-danger' : 'alert-success')
            .text(text)
            .append('<button type="button" class="btn-close" data-bs-dismiss="alert" aria-label="Kapat"></button>');
        $board.find('.cd-page-header').after($alert);
        setTimeout(function () { bootstrap.Alert.getOrCreateInstance($alert[0]).close(); }, 4000);
    }

    /** cashier: Yönetici / Kasiyer; barista ödeme, teslim ve iptal düğmelerini görmez. */
    function orderCard(o, isNew, cashier) {
        var $card = $('<article class="cd-order">').toggleClass('is-new', isNew);
        $('<div class="cd-order-head">')
            .append($('<span class="cd-order-no">').text('#' + o.orderId))
            .append($('<span class="cd-order-time">').text(o.time + ' · ' + o.minutes + ' dk'))
            .appendTo($card);
        var $ul = $('<ul>');
        $.each(o.lines, function (i, l) {
            var $li = $('<li>').text(l.quantity + ' × ' + l.product);
            if (l.note) {
                $li.append($('<small>').text(l.note));
            }
            $ul.append($li);
        });
        $card.append($ul);
        $('<div class="d-flex justify-content-between align-items-center mb-2">')
            .append($('<strong>').text(formatMoney(o.total)))
            .append(paymentBadge(o))
            .appendTo($card);
        var $actions = $('<div class="d-flex flex-wrap gap-1">');
        if (!o.paid && cashier && o.status === 'READY') {   // ödeme teslimde: sadece hazır siparişte, ödenince teslim edildi olur
            $actions.append($('<button type="button" class="btn btn-success">').attr('data-pay', o.orderId)
                .append('<i class="bi bi-wallet2"></i>').append(document.createTextNode(' Ödeme al')));
        }
        if (o.nextLabel && (cashier || o.status !== 'READY')) {
            $actions.append($('<button type="button" class="btn">')
                .addClass(o.status === 'READY' ? 'btn-success' : 'btn-primary')
                .attr({ 'data-act': 'advance', 'data-id': o.orderId }).text(o.nextLabel));
        }
        if (o.status !== 'DELIVERED' && cashier) {
            $actions.append($('<button type="button" class="btn btn-outline-danger">').attr({ 'data-act': 'cancel', 'data-id': o.orderId }).text('İptal'));
        }
        $card.append($actions);
        return $card;
    }

    /** Ödeme etiketi: kartla / nakit ödendi (yeşil) ya da ödenmedi (kırmızı). */
    function paymentBadge(o) {
        if (!o.paid) {
            return $('<span class="badge text-bg-danger fw-normal">').text('Ödenmedi');
        }
        var card = o.paymentMethod === 'CARD';
        return $('<span class="badge text-bg-light border text-success fw-normal">')
            .append($('<i class="bi">').addClass(card ? 'bi-credit-card' : 'bi-cash-coin'))
            .append(document.createTextNode(card ? ' Kartla ödendi' : ' Nakit ödendi'));
    }

    function render(data) {
        var s = data.summary, cashier = !!s;   // gün özeti sadece Yönetici / Kasiyere gelir
        if (s) {
            $('#sumOrders').text(s.orderCount);
            $('#sumOpen').text(s.openCount);
            $('#sumReady').text(s.readyCount);
            $('#sumCollected').text(formatMoney(s.collected));
            $('#sumAwaiting').text(formatMoney(s.awaiting));
            $('#sumCancelled').text(s.cancelledCount);
            $('#sumTop').text(s.topProducts.length ? 'En çok: ' + s.topProducts.join(', ') : '—');
        }

        var ids = new Set();
        byId = {};
        $board.find('.cd-col').each(function () {
            var $col = $(this), status = $col.data('status');
            var orders = $.grep(data.orders, function (o) { return o.status === status; });
            var $body = $col.find('.cd-col-body').empty();
            $.each(orders, function (i, o) {
                var isNew = known !== null && !known.has(o.orderId);
                ids.add(o.orderId);
                byId[o.orderId] = o;
                $body.append(orderCard(o, isNew, cashier));
            });
            $col.find('[data-count]').text(orders.length);
        });
        known = ids;
        $('#lastUpdate').text(new Date().toLocaleTimeString('tr-TR'));
    }

    function load() {
        $.getJSON(api).done(render).fail(function () {
            $('#lastUpdate').text('bağlantı yok, yeniden deneniyor');
        });
    }

    $board.on('click', '[data-act]', function () {
        var $button = $(this), act = $button.data('act'), id = $button.data('id');
        if (act === 'cancel' && !window.confirm('#' + id + ' iptal edilsin mi?')) {
            return;
        }
        $button.prop('disabled', true);
        $.post(actionBase + id + '/' + act)
            .done(function (res) { message(res.message); })
            .fail(function (xhr) { message((xhr.responseJSON && xhr.responseJSON.error) || 'İşlem yapılamadı.', true); })
            .always(load);
    });

    // ---------------------------------------------------------------- kasada ödeme penceresi (POS)
    var $pay = $('#payModal'), payOrder = null;

    function payMethod() {
        return $('input[name="payMethod"]:checked').val();
    }

    /** Nakit: alınan tutar toplamı karşılamıyorsa düğme kapalı; kartta tutarı POS cihazı çeker. */
    function updatePay() {
        var cash = payMethod() === 'CASH', given = parseFloat($('#cashGiven').val()) || 0;
        $('#cashBox').prop('hidden', !cash);
        $('#cashChange').text(given >= payOrder.total ? formatMoney(given - payOrder.total) : '—');
        $('#payConfirm').prop('disabled', cash && given < payOrder.total);
    }

    $board.on('click', '[data-pay]', function () {
        payOrder = byId[$(this).data('pay')];
        $('#payOrder').text('#' + payOrder.orderId);
        $('#payLines').empty().append($.map(payOrder.lines, function (l) { return $('<li>').text(l.quantity + ' × ' + l.product); }));
        $('#payTotal').text(formatMoney(payOrder.total));
        $('[data-cash]').each(function () {   // toplamdan küçük banknot düğmeleri kapalı
            $(this).prop('disabled', $(this).data('cash') !== 'exact' && $(this).data('cash') < payOrder.total);
        });
        $('#payCash').prop('checked', true);
        $('#cashGiven').val('');
        $('#payError').prop('hidden', true);
        updatePay();
        bootstrap.Modal.getOrCreateInstance($pay[0]).show();
    });
    $pay.on('input change', 'input', updatePay);
    $pay.on('click', '[data-cash]', function () {
        $('#cashGiven').val($(this).data('cash') === 'exact' ? payOrder.total : $(this).data('cash'));
        updatePay();
    });
    $pay.on('shown.bs.modal', function () { $('#cashGiven').trigger('focus'); });

    $('#payConfirm').on('click', function () {
        var $button = $(this).prop('disabled', true), method = payMethod();
        var change = (parseFloat($('#cashGiven').val()) || 0) - payOrder.total;
        $.post(actionBase + payOrder.orderId + '/pay', { method: method })
            .done(function (res) {
                bootstrap.Modal.getInstance($pay[0]).hide();
                message(res.message + (method === 'CASH' ? ' Para üstü: ' + formatMoney(change) + '.' : ''));
            })
            .fail(function (xhr) {
                $('#payError').text((xhr.responseJSON && xhr.responseJSON.error) || 'Ödeme kaydedilemedi.').prop('hidden', false);
                $button.prop('disabled', false);
            })
            .always(load);
    });

    load();
    setInterval(load, 5000);
});
