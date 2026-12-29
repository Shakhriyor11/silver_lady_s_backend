package com.portfolio.silver_lady_s.pos.returns;

import com.portfolio.silver_lady_s.entity.Product;
import com.portfolio.silver_lady_s.entity.ProductSizeEntry;
import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.exception.NotFoundException;
import com.portfolio.silver_lady_s.pos.auth.PosActors;
import com.portfolio.silver_lady_s.pos.auth.PosUser;
import com.portfolio.silver_lady_s.pos.cashback.PosCashbackLedger;
import com.portfolio.silver_lady_s.pos.common.PosApiException;
import com.portfolio.silver_lady_s.pos.common.PosAuditRepository;
import com.portfolio.silver_lady_s.pos.common.PosTime;
import com.portfolio.silver_lady_s.pos.domain.Money;
import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import com.portfolio.silver_lady_s.pos.domain.RefundCalculator;
import com.portfolio.silver_lady_s.pos.returns.PosReturnDtos.*;
import com.portfolio.silver_lady_s.pos.returns.PosReturnRepository.SaleHeader;
import com.portfolio.silver_lady_s.pos.returns.PosReturnRepository.SaleItemRow;
import com.portfolio.silver_lady_s.pos.sale.PosSaleDtos.StockLevel;
import com.portfolio.silver_lady_s.pos.sale.PosSaleRepository;
import com.portfolio.silver_lady_s.pos.settings.PosSettings;
import com.portfolio.silver_lady_s.pos.settings.PosSettingsService;
import com.portfolio.silver_lady_s.repository.ProductRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Bekor qilish va qaytarish (kassa dasturidagi ReturnService qoidalari):
 *  - VOID: butun chek, faqat sotuv kuni (do'kon vaqti bo'yicha) va undan oldin qaytarish bo'lmagan; tovar doim omborga qaytadi.
 *  - RETURN: istalgan vaqtda, qisman yoki to'liq; omborga qaytishi sozlamaga bog'liq.
 *  - Cashback bilan to'langan qism → mijoz balansiga (yangi lot, amaldagi muddat sozlamasi bilan).
 *  - Shu sotuvdan berilgan cashback → balansdan qaytarib olinadi; yetmasa qaytariladigan puldan ushlab qolinadi.
 *  - Pul asl to'lov turlariga ularning ulushida qaytariladi.
 * Hammasi bitta tranzaksiyada; uuid bo'yicha idempotent. Qulf tartibi: sotuv → mahsulotlar (id tartibida) → mijoz.
 */
@Service
@Slf4j
public class PosReturnService {

    private final PosActors actors;
    private final PosSettingsService settings;
    private final PosReturnRepository repo;
    private final PosSaleRepository sales;
    private final PosCashbackLedger ledger;
    private final PosAuditRepository audit;
    private final ProductRepository products;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PosReturnService(PosActors actors, PosSettingsService settings, PosReturnRepository repo, PosSaleRepository sales,
                            PosCashbackLedger ledger, PosAuditRepository audit, ProductRepository products, JdbcClient jdbc,
                            Clock posClock, PlatformTransactionManager txManager) {
        this.actors = actors;
        this.settings = settings;
        this.repo = repo;
        this.sales = sales;
        this.ledger = ledger;
        this.audit = audit;
        this.products = products;
        this.jdbc = jdbc;
        this.clock = posClock;
        this.tx = new TransactionTemplate(txManager);
    }

    public record Done(RefundResponse refund, boolean created) {
    }

    // ── o'qish ───────────────────────────────────────────────────────────────────────────────────────────────────
    @Transactional(readOnly = true)
    public SaleDetailsResponse details(long actorId, long saleId) {
        actors.active(actorId);
        return toDetails(repo.findHeader(saleId).orElseThrow(() -> new NotFoundException("Sotuv topilmadi")), clock.instant());
    }

    @Transactional(readOnly = true)
    public SaleDetailsResponse byReceipt(long actorId, String receiptNo) {
        actors.active(actorId);
        String receipt = receiptNo == null ? "" : receiptNo.trim();
        long id = repo.findSaleIdByReceipt(receipt).orElseThrow(() -> new NotFoundException("Chek topilmadi: " + receipt));
        return toDetails(repo.findHeader(id).orElseThrow(), clock.instant());
    }

    @Transactional(readOnly = true)
    public List<SaleDetailsResponse> recent(long actorId, int limit) {
        actors.active(actorId);
        Instant now = clock.instant();
        return repo.recent(Math.max(1, Math.min(limit, 100))).stream().map(h -> toDetails(h, now)).toList();
    }

    private SaleDetailsResponse toDetails(SaleHeader s, Instant now) {
        List<SaleLineView> lines = repo.items(s.id()).stream()
                .map(i -> new SaleLineView(i.id(), i.name(), i.sizeLabel(), i.qty(), i.returnedQty(), i.qty() - i.returnedQty(), i.lineTotalTiyin()))
                .toList();
        List<PaymentView> payments = repo.payments(s.id()).entrySet().stream()
                .map(e -> new PaymentView(e.getKey(), e.getValue().tiyin())).toList();
        String blocked = voidRejection(s, now);
        return new SaleDetailsResponse(s.id(), s.uuid(), s.receiptNo(), s.status(), s.createdAt(), s.cashierName(), s.customerId(),
                s.customerName(), s.totalTiyin(), s.cashbackSpentTiyin(), s.cashbackEarnedTiyin(), lines, payments, blocked == null, blocked);
    }

    // ── yozish ───────────────────────────────────────────────────────────────────────────────────────────────────
    public Done voidSale(long actorId, long saleId, VoidRequest req) {
        return run(req.uuid(), actorId, saleId, () -> tx.execute(s -> apply(actorId, saleId, req.uuid(), "VOID", req.reason(), null)));
    }

    public Done returnItems(long actorId, long saleId, ReturnRequest req) {
        Map<Long, Integer> wanted = new TreeMap<>();
        for (ReturnLineRequest l : req.lines()) wanted.merge(l.saleItemId(), l.qty(), Math::addExact);
        return run(req.uuid(), actorId, saleId, () -> tx.execute(s -> apply(actorId, saleId, req.uuid(), "RETURN", req.reason(), wanted)));
    }

    private Done run(UUID uuid, long actorId, long saleId, java.util.function.Supplier<Done> action) {
        try {
            return action.get();
        } catch (DataIntegrityViolationException e) {
            // shu uuid parallel so'rovda bizdan oldin yozildi
            return tx.execute(s -> repo.findReturnByUuid(uuid).map(saved -> {
                if (saved.saleId() != saleId || saved.cashierId() != actorId) throw reused();
                return new Done(response(saved.id(), saleId), false);
            }).orElseThrow(() -> e));
        }
    }

    private static PosApiException reused() {
        return new PosApiException(HttpStatus.CONFLICT, "UUID_REUSED", "Bu uuid boshqa ma'lumot bilan allaqachon ishlatilgan", null);
    }

    /** wanted == null — VOID (barcha qatorlar to'liq) */
    private Done apply(long actorId, long saleId, UUID uuid, String type, String rawReason, Map<Long, Integer> wanted) {
        PosUser cashier = actors.active(actorId);
        PosSettings.Returns rules = settings.returns();
        String reason = checkReason(rawReason, type.equals("VOID") ? rules.voidReasonRequired() : rules.returnReasonRequired(),
                type.equals("VOID") ? "Bekor qilish" : "Qaytarish");

        var existing = repo.findReturnByUuid(uuid);
        if (existing.isPresent()) return replay(existing.get(), cashier, saleId, type, wanted);

        Instant now = clock.instant();
        SaleHeader sale = repo.lockSale(saleId).orElseThrow(() -> new NotFoundException("Sotuv topilmadi"));
        existing = repo.findReturnByUuid(uuid);                     // qulf kutilganda parallel so'rov yozib bo'lgan bo'lishi mumkin
        if (existing.isPresent()) return replay(existing.get(), cashier, saleId, type, wanted);

        if (type.equals("VOID")) {
            String blocked = voidRejection(sale, now);
            if (blocked != null) throw new BadRequestException(blocked);
        } else if (sale.status().equals("VOIDED")) {
            throw new BadRequestException("Bu chek bekor qilingan");
        }

        Long shiftId = sales.openShiftId(cashier.id()).orElse(null);
        if (shiftId == null && settings.shifts().required()) throw new BadRequestException("Avval smenani oching");

        List<SaleItemRow> allItems = repo.items(saleId);
        Map<Long, SaleItemRow> byId = new LinkedHashMap<>();
        allItems.forEach(i -> byId.put(i.id(), i));
        Map<Long, Integer> qtyByItem = new LinkedHashMap<>();
        if (wanted == null) allItems.forEach(i -> qtyByItem.put(i.id(), i.qty()));
        else qtyByItem.putAll(wanted);

        record Part(SaleItemRow item, int qty, long refund, Long cost, long spent, long earned) {
        }
        List<Part> parts = new ArrayList<>();
        for (Map.Entry<Long, Integer> e : qtyByItem.entrySet()) {
            SaleItemRow item = byId.get(e.getKey());
            if (item == null) throw new BadRequestException("Mahsulot bu chekka tegishli emas");
            int q = e.getValue();
            int left = item.qty() - item.returnedQty();
            if (q > left) throw new BadRequestException("'" + item.name() + "' dan ko'pi bilan " + left + " dona qaytarish mumkin");
            int before = item.returnedQty();
            parts.add(new Part(item, q,
                    RefundCalculator.share(item.lineTotalTiyin(), before, q, item.qty()),
                    item.unitCostTiyin() == null ? null : item.unitCostTiyin() * q,
                    RefundCalculator.share(item.lineCashbackSpentTiyin(), before, q, item.qty()),
                    RefundCalculator.share(item.lineCashbackEarnedTiyin(), before, q, item.qty())));
        }

        // Qulflar: mahsulotlar (id tartibida) → mijoz
        boolean restock = type.equals("VOID") || rules.restockOnReturn();
        Map<Long, Product> locked = new LinkedHashMap<>();
        if (restock) {
            TreeSet<Long> ids = new TreeSet<>();
            parts.forEach(p -> ids.add(p.item().productId()));
            products.findAllByIdsForUpdate(new ArrayList<>(ids)).forEach(p -> locked.put(p.getId(), p));
        }
        sales.lockCustomer(sale.customerId());

        long gross = parts.stream().mapToLong(Part::refund).sum();
        long restored = parts.stream().mapToLong(Part::spent).sum();
        long toReverse = parts.stream().mapToLong(Part::earned).sum();
        long moneyPart = gross - restored;

        // Berilgan cashbackni qaytarib olish: avval sarflangan qism balansga qaytadi, keyin shu balansdan olinadi;
        // yetmagani (withheld) puldan ushlab qolinadi. Summalar yozuvdan oldin hisoblanadi — CHECK ularni talab qiladi.
        long availableAfterRestore = ledger.balanceTiyin(sale.customerId(), now) + restored;
        long reversed = Math.min(toReverse, availableAfterRestore);
        long withheld = Math.min(toReverse - reversed, moneyPart);
        long refundMoney = moneyPart - withheld;

        Map<PaymentMethod, Money> split = RefundCalculator.splitByPayments(repo.payments(saleId), repo.refundedByMethod(saleId),
                Money.ofTiyin(refundMoney));

        long returnId = repo.insertReturn(uuid, saleId, type, cashier.id(), shiftId, reason, gross, refundMoney, restored, reversed,
                withheld, restock, now);
        for (Part p : parts) {
            repo.insertItem(returnId, p.item().id(), p.qty(), p.refund(), p.cost(), p.spent(), p.earned());
            if (restock) restockItem(saleId, returnId, type, p.item(), p.qty(), locked.get(p.item().productId()), now);
        }
        products.flush();
        split.forEach((method, amount) -> repo.insertRefundPayment(returnId, method, amount.tiyin()));
        Money cashRefund = split.get(PaymentMethod.CASH);
        if (cashRefund != null && shiftId != null) {
            repo.insertCashMovement(shiftId, -cashRefund.tiyin(), saleId, returnId, now);
        }

        if (restored > 0) {
            int days = settings.cashback().expiryDays();
            Instant expiresAt = days == 0 ? null : now.plus(Duration.ofDays(days));
            ledger.restoreSpend(sale.customerId(), restored, saleId, returnId, expiresAt, cashier.id(), now);
        }
        if (reversed > 0) {
            long actual = ledger.reverseEarn(sale.customerId(), reversed, saleId, returnId, cashier.id(), now);
            if (actual != reversed) throw new IllegalStateException("Cashback qaytarib olish hisobi mos kelmadi");
        }

        boolean fullyReturned = repo.items(saleId).stream().allMatch(i -> i.returnedQty() == i.qty());
        repo.updateSaleStatus(saleId, type.equals("VOID") ? "VOIDED" : fullyReturned ? "RETURNED" : "PARTIALLY_RETURNED");

        audit.log(cashier.id(), type.equals("VOID") ? "SALE_VOIDED" : "SALE_RETURNED", "sale_return", returnId,
                "receipt=" + sale.receiptNo() + ", gross=" + Money.ofTiyin(gross) + ", money=" + Money.ofTiyin(refundMoney)
                        + (withheld > 0 ? ", withheld=" + Money.ofTiyin(withheld) : "") + ", restock=" + restock);
        return new Done(response(returnId, saleId), true);
    }

    /** Omborga qaytarish; mahsulot yoki o'lcham saytdan o'chirilgan bo'lsa qaytarib bo'lmaydi — yozuvda shortfall bo'ladi */
    private void restockItem(long saleId, long returnId, String type, SaleItemRow item, int qty, Product product, Instant now) {
        Long entryId = item.sizeEntryId();
        Integer resulting = null;
        int applied = 0;
        if (product != null) {
            if (entryId != null && !product.getSizeEntries().isEmpty()) {
                ProductSizeEntry entry = product.getSizeEntries().stream().filter(e -> e.getId().equals(entryId)).findFirst().orElse(null);
                if (entry != null) {
                    entry.setQuantity(entry.getQuantity() + qty);
                    product.setStockQuantity(product.getStockQuantity() + qty);
                    resulting = entry.getQuantity();
                    applied = qty;
                }
            } else if (entryId == null && product.getSizeEntries().isEmpty()) {
                product.setStockQuantity(product.getStockQuantity() + qty);
                resulting = product.getStockQuantity();
                applied = qty;
            }
        }
        if (applied == 0) {
            log.warn("POS restock not applied: sale={} return={} product={} size={}", saleId, returnId, item.productId(), entryId);
        }
        repo.insertStockMovement(saleId, returnId, item.productId(), entryId, type, qty, applied, resulting, now);
    }

    // ── takror yuborish ──────────────────────────────────────────────────────────────────────────────────────────
    private Done replay(PosReturnRepository.SavedReturn saved, PosUser cashier, long saleId, String type, Map<Long, Integer> wanted) {
        boolean same = saved.saleId() == saleId && saved.cashierId() == cashier.id() && saved.type().equals(type);
        if (same && wanted != null) same = repo.returnedQtyByItem(saved.id()).equals(wanted);
        if (!same) {
            log.warn("POS return uuid {} reused with different data", saved.uuid());
            throw reused();
        }
        return new Done(response(saved.id(), saleId), false);
    }

    private RefundResponse response(long returnId, long saleId) {
        var r = repo.findReturn(returnId);
        String status = jdbc.sql("SELECT status FROM pos_sales WHERE id = :id").param("id", saleId).query(String.class).single();
        List<PaymentView> byMethod = repo.refundPayments(returnId).entrySet().stream()
                .map(e -> new PaymentView(e.getKey(), e.getValue().tiyin())).toList();
        List<StockLevel> stock = new ArrayList<>();
        if (r.restocked()) {
            for (SaleItemRow i : repo.items(saleId)) {
                if (i.returnedQty() > 0) findStock(i.productId(), i.sizeEntryId()).ifPresent(stock::add);
            }
        }
        return new RefundResponse(r.id(), r.uuid(), r.type(), status, r.gross(), r.money(), byMethod, r.restored(), r.reversed(),
                r.withheld(), r.restocked(), stock);
    }

    private Optional<StockLevel> findStock(long productId, Long sizeEntryId) {
        Optional<Integer> qty = sizeEntryId != null
                ? jdbc.sql("SELECT quantity FROM product_size_stock WHERE id = :id AND product_id = :p").param("id", sizeEntryId).param("p", productId)
                        .query(Integer.class).optional()
                : jdbc.sql("SELECT stock_quantity FROM products WHERE id = :p").param("p", productId).query(Integer.class).optional();
        return qty.map(q -> new StockLevel(productId, sizeEntryId, q));
    }

    // ── qoidalar ─────────────────────────────────────────────────────────────────────────────────────────────────
    /** null — bekor qilish mumkin; aks holda sababi */
    private String voidRejection(SaleHeader sale, Instant now) {
        if (!sale.status().equals("COMPLETED") || repo.countReturns(sale.id()) > 0) {
            return "Bu chekdan qaytarish bo'lgan yoki u bekor qilingan — bekor qilib bo'lmaydi";
        }
        if (!sale.createdAt().atZone(PosTime.SHOP_ZONE).toLocalDate().equals(now.atZone(PosTime.SHOP_ZONE).toLocalDate())) {
            return "Chekni faqat sotuv kuni bekor qilish mumkin. Keyin — qaytarish orqali";
        }
        return null;
    }

    private static String checkReason(String reason, boolean required, String operation) {
        String clean = reason == null ? "" : reason.trim();
        if (clean.isEmpty()) {
            if (required) throw new BadRequestException(operation + " sababini kiriting");
            return null;
        }
        if (clean.length() > 500) throw new BadRequestException("Sabab 500 belgidan oshmasin");
        return clean;
    }
}
