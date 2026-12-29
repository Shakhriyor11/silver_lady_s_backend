package com.portfolio.silver_lady_s.pos.sale;

import com.portfolio.silver_lady_s.entity.Product;
import com.portfolio.silver_lady_s.entity.ProductSizeEntry;
import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.exception.NotFoundException;
import com.portfolio.silver_lady_s.pos.auth.PosActors;
import com.portfolio.silver_lady_s.pos.auth.PosRole;
import com.portfolio.silver_lady_s.pos.auth.PosUser;
import com.portfolio.silver_lady_s.pos.cashback.PosCashbackLedger;
import com.portfolio.silver_lady_s.pos.common.PosApiException;
import com.portfolio.silver_lady_s.pos.common.PosAuditRepository;
import com.portfolio.silver_lady_s.pos.common.PosTime;
import com.portfolio.silver_lady_s.pos.customer.PosCustomerRepository;
import com.portfolio.silver_lady_s.pos.domain.Allocation;
import com.portfolio.silver_lady_s.pos.domain.CashbackCalculator;
import com.portfolio.silver_lady_s.pos.domain.Checkout;
import com.portfolio.silver_lady_s.pos.domain.ManualDiscount;
import com.portfolio.silver_lady_s.pos.domain.Money;
import com.portfolio.silver_lady_s.pos.domain.PriceCalculator;
import com.portfolio.silver_lady_s.pos.domain.PaymentMethod;
import com.portfolio.silver_lady_s.pos.domain.PricedLine;
import com.portfolio.silver_lady_s.pos.domain.QuoteLine;
import com.portfolio.silver_lady_s.pos.domain.SaleCalculator;
import com.portfolio.silver_lady_s.pos.domain.SaleQuote;
import com.portfolio.silver_lady_s.pos.sale.PosSaleDtos.*;
import com.portfolio.silver_lady_s.pos.settings.PosSettings;
import com.portfolio.silver_lady_s.pos.settings.PosSettingsService;
import com.portfolio.silver_lady_s.repository.ProductRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Sotuv. Narx, chegirma limiti, cashback qoidalari va qoldiq HAR DOIM serverda qayta hisoblanadi — kassa yuborgan
 * summaga ishonilmaydi. {@link #complete} bitta tranzaksiya: sotuv + qatorlar + to'lovlar + qoldiq + cashback + chek raqami + audit.
 * Qulflar doimiy tartibda: mahsulotlar (id o'sish tartibida, sayt buyurtmalari bilan bir xil qulf) → mijoz → chek hisoblagichi.
 */
@Service
@Slf4j
public class PosSaleService {

    private final PosActors actors;
    private final PosSettingsService settings;
    private final PosCustomerRepository customers;
    private final PosSaleRepository sales;
    private final PosCashbackLedger ledger;
    private final PosAuditRepository audit;
    private final ProductRepository products;
    private final Clock clock;
    private final TransactionTemplate tx;

    public PosSaleService(PosActors actors, PosSettingsService settings, PosCustomerRepository customers, PosSaleRepository sales,
                          PosCashbackLedger ledger, PosAuditRepository audit, ProductRepository products, Clock posClock,
                          PlatformTransactionManager txManager) {
        this.actors = actors;
        this.settings = settings;
        this.customers = customers;
        this.sales = sales;
        this.ledger = ledger;
        this.audit = audit;
        this.products = products;
        this.clock = posClock;
        this.tx = new TransactionTemplate(txManager);
    }

    /** natija + yangi yaratildimi (false — shu uuid bilan sotuv oldin yozilgan, saqlangan natija qaytdi) */
    public record Completed(SaleResponse sale, boolean created) {
    }

    // ── yozmasdan hisob ──────────────────────────────────────────────────────────────────────────────────────────
    @Transactional(readOnly = true)
    public QuoteResponse quote(long actorId, QuoteRequest req) {
        PosUser cashier = actors.active(actorId);
        Instant now = clock.instant();
        List<LineKey> keys = mergeLines(req.lines());
        Map<Long, Product> byId = loadProducts(keys, false);
        Prepared p = prepare(cashier, req.customerId(), keys, byId, req.discount(), req.cashbackToSpend(), settings.cashback(), now);
        return toQuoteResponse(p);
    }

    // ── sotuv ────────────────────────────────────────────────────────────────────────────────────────────────────
    public Completed complete(long actorId, SaleRequest req) {
        if (Boolean.TRUE.equals(req.offline())) {
            throw new BadRequestException("Oflayn sotuv hali qo'llab-quvvatlanmaydi");
        }
        try {
            return tx.execute(status -> doComplete(actorId, req));
        } catch (DataIntegrityViolationException e) {
            // Shu uuid parallel so'rovda bizdan oldin yozildi — bizning tranzaksiya bekor bo'ldi, saqlanganini qaytaramiz
            return tx.execute(status -> sales.findByUuid(req.uuid())
                    .map(saved -> replay(saved, actorId, req))
                    .orElseThrow(() -> e));
        }
    }

    private Completed doComplete(long actorId, SaleRequest req) {
        PosUser cashier = actors.active(actorId);

        var saved = sales.findByUuid(req.uuid());
        if (saved.isPresent()) return replay(saved.get(), actorId, req);

        Instant now = clock.instant();
        PosSettings.Shifts shiftRules = settings.shifts();
        PosSettings.Cashback cashbackRules = settings.cashback();

        List<LineKey> keys = mergeLines(req.lines());
        Map<Long, Product> byId = loadProducts(keys, true);          // 1) mahsulotlar (id tartibida)
        sales.lockCustomer(req.customerId());                        // 2) mijoz

        Long shiftId = sales.openShiftId(cashier.id()).orElse(null);
        if (shiftId == null && shiftRules.required()) {
            throw new BadRequestException("Avval smenani oching");
        }

        Prepared p = prepare(cashier, req.customerId(), keys, byId, req.discount(), req.cashbackToSpend(), cashbackRules, now);
        Checkout checkout = p.checkout();
        SaleQuote quote = checkout.sale();

        if (req.expectedTotal() != null && req.expectedTotal() != quote.total().tiyin()) {
            throw new PosApiException(HttpStatus.CONFLICT, "PRICE_CHANGED",
                    "Narx o'zgargan: yangi chek summasi " + quote.total().formatted(), Map.of("quote", toQuoteResponse(p)));
        }
        for (LineInfo li : p.infos()) {
            if (li.qty() > li.available()) {
                throw new PosApiException(HttpStatus.CONFLICT, "INSUFFICIENT_STOCK",
                        "'" + li.title() + "' yetarli emas. Mavjud: " + Math.max(0, li.available()) + " dona, so'ralgan: " + li.qty() + " dona",
                        stockExtra(li));
            }
        }
        long change = validatePayments(req.payments(), checkout.amountDue().tiyin());

        String receiptNo = sales.nextReceiptNo(ZonedDateTime.ofInstant(now, PosTime.SHOP_ZONE).getYear());   // 3) chek hisoblagichi
        long saleId = sales.insertSale(req.uuid(), receiptNo, cashier.id(), req.customerId(), shiftId, checkout, change,
                req.clientCreatedAt(), now);

        // Cashback qatorlarga ularning summasiga proporsional taqsimlanadi (qaytarishda tuzatish uchun)
        long[] weights = quote.lines().stream().mapToLong(l -> l.lineTotal().tiyin()).toArray();
        long[] spentByLine = Allocation.largestRemainder(checkout.cashbackSpent().tiyin(), weights, quote.total().tiyin());
        long[] earnedByLine = Allocation.largestRemainder(checkout.cashbackEarned().tiyin(), weights, quote.total().tiyin());

        for (int i = 0; i < quote.lines().size(); i++) {
            LineInfo li = p.infos().get(i);
            QuoteLine line = quote.lines().get(i);
            Long entryId = li.entry() == null ? null : li.entry().getId();
            sales.insertItem(saleId, i + 1, line, li.product().getId(), entryId, li.unitCostTiyin(), spentByLine[i], earnedByLine[i]);

            // Saytdagi qoldiq: o'lchamli mahsulotda o'lcham qoldig'i va umumiy yig'indi birga kamayadi (PosServiceImpl bilan bir xil)
            int resulting;
            if (li.entry() != null) {
                li.entry().setQuantity(li.entry().getQuantity() - li.qty());
                li.product().setStockQuantity(Math.max(0, li.product().getStockQuantity() - li.qty()));
                resulting = li.entry().getQuantity();
            } else {
                li.product().setStockQuantity(li.product().getStockQuantity() - li.qty());
                resulting = li.product().getStockQuantity();
            }
            sales.insertStockMovement(saleId, li.product().getId(), entryId, -li.qty(), -li.qty(), resulting, now);
        }
        products.flush();

        for (PaymentRequest pay : nullToEmpty(req.payments())) {
            sales.insertPayment(saleId, pay.method().name(), pay.amount(), pay.tendered());
            // Kassaga sof naqd tushadi (qaytim berilgani uchun tendered emas, amount)
            if (pay.method() == PaymentMethod.CASH && shiftId != null) {
                sales.insertCashMovement(shiftId, "SALE", pay.amount(), saleId, now);
            }
        }

        if (checkout.cashbackSpent().isPositive()) {
            ledger.spend(req.customerId(), checkout.cashbackSpent().tiyin(), saleId, cashier.id(), now);
        }
        if (checkout.cashbackEarned().isPositive()) {
            Instant expiresAt = cashbackRules.expiryDays() == 0 ? null : now.plus(Duration.ofDays(cashbackRules.expiryDays()));
            ledger.earn(req.customerId(), checkout.cashbackEarned().tiyin(), saleId, expiresAt, cashier.id(), now);
        }

        audit.log(cashier.id(), "SALE_COMPLETED", "sale", saleId,
                "receipt=" + receiptNo + ", total=" + quote.total()
                        + (quote.manualDiscount().isZero() ? "" : ", manualDiscount=" + quote.manualDiscount())
                        + (checkout.cashbackSpent().isZero() ? "" : ", cashbackSpent=" + checkout.cashbackSpent())
                        + (checkout.cashbackEarned().isZero() ? "" : ", cashbackEarned=" + checkout.cashbackEarned()));

        List<StockLevel> stock = p.infos().stream()
                .map(li -> new StockLevel(li.product().getId(), li.entry() == null ? null : li.entry().getId(),
                        li.entry() != null ? li.entry().getQuantity() : li.product().getStockQuantity()))
                .toList();
        return new Completed(sales.load(saleId, stock), true);
    }

    // ── takror yuborish ──────────────────────────────────────────────────────────────────────────────────────────
    /** Shu uuid bilan sotuv bor: ma'lumot bir xil bo'lsa saqlangan natija, boshqacha bo'lsa 409 */
    private Completed replay(PosSaleRepository.SavedSale saved, long actorId, SaleRequest req) {
        boolean same = saved.cashierId() == actorId
                && saved.customerId() == req.customerId()
                && saved.cashbackSpent() == (req.cashbackToSpend() == null ? 0 : req.cashbackToSpend())
                && sameDiscount(saved, req.discount())
                && sameLines(saved.id(), req.lines())
                && samePayments(saved.id(), req.payments());
        if (!same) {
            log.warn("POS sale uuid {} reused with different data", req.uuid());
            throw new PosApiException(HttpStatus.CONFLICT, "UUID_REUSED", "Bu uuid boshqa ma'lumot bilan allaqachon ishlatilgan", null);
        }
        List<StockLevel> stock = sales.items(saved.id()).stream()
                .map(l -> sales.currentStock(l.productId(), l.sizeEntryId())).distinct().toList();
        return new Completed(sales.load(saved.id(), stock), false);
    }

    private static boolean sameDiscount(PosSaleRepository.SavedSale saved, DiscountRequest d) {
        ManualDiscount md = toDomain(d);
        String type = md.type() == ManualDiscount.Type.NONE ? null : md.type().name();
        return Objects.equals(saved.discountType(), type) && Objects.equals(saved.discountValue(), md.storedValue());
    }

    private boolean sameLines(long saleId, List<LineRequest> requested) {
        Map<LineKey, Integer> want = new TreeMap<>();
        mergeLines(requested).forEach(k -> want.merge(k.withoutQty(), k.qty(), Integer::sum));
        Map<LineKey, Integer> have = new TreeMap<>();
        sales.items(saleId).forEach(l -> have.merge(new LineKey(l.productId(), l.sizeEntryId(), 0), l.qty(), Integer::sum));
        return want.equals(have);
    }

    private boolean samePayments(long saleId, List<PaymentRequest> requested) {
        Map<PaymentMethod, List<Long>> want = nullToEmpty(requested).stream()
                .collect(Collectors.toMap(PaymentRequest::method, p -> java.util.Arrays.asList(p.amount(), p.tendered()), (a, b) -> a));
        Map<PaymentMethod, List<Long>> have = sales.payments(saleId).stream()
                .collect(Collectors.toMap(PaymentResponse::method, p -> java.util.Arrays.asList(p.amount(), p.tendered())));
        return want.equals(have) && nullToEmpty(requested).size() == have.size();
    }

    // ── hisob ────────────────────────────────────────────────────────────────────────────────────────────────────
    private record LineKey(long productId, Long sizeEntryId, int qty) implements Comparable<LineKey> {
        LineKey withoutQty() {
            return new LineKey(productId, sizeEntryId, 0);
        }

        @Override
        public int compareTo(LineKey o) {
            int c = Long.compare(productId, o.productId);
            if (c != 0) return c;
            return Long.compare(sizeEntryId == null ? -1 : sizeEntryId, o.sizeEntryId == null ? -1 : o.sizeEntryId);
        }
    }

    private record LineInfo(Product product, ProductSizeEntry entry, int qty, int available, String title, Long unitCostTiyin) {
    }

    private record Prepared(List<LineInfo> infos, Checkout checkout) {
    }

    /** Bir xil (mahsulot, o'lcham) ikki marta kelsa — bitta qatorga birlashtiriladi (qoldiq tekshiruvi to'g'ri bo'lishi uchun) */
    private static List<LineKey> mergeLines(List<LineRequest> lines) {
        Map<LineKey, Integer> merged = new LinkedHashMap<>();
        for (LineRequest l : lines) {
            if (l.qty() <= 0) throw new BadRequestException("Miqdor musbat bo'lishi kerak");
            merged.merge(new LineKey(l.productId(), l.sizeEntryId(), 0), l.qty(), Math::addExact);
        }
        List<LineKey> result = new ArrayList<>();
        merged.forEach((k, qty) -> result.add(new LineKey(k.productId(), k.sizeEntryId(), qty)));
        return result;
    }

    private Map<Long, Product> loadProducts(List<LineKey> keys, boolean forUpdate) {
        Set<Long> ids = new TreeSet<>();
        keys.forEach(k -> ids.add(k.productId()));
        List<Product> found = forUpdate ? products.findAllByIdsForUpdate(new ArrayList<>(ids)) : products.findAllById(ids);
        Map<Long, Product> byId = new LinkedHashMap<>();
        found.forEach(p -> byId.put(p.getId(), p));
        return byId;
    }

    private Prepared prepare(PosUser cashier, Long customerId, List<LineKey> keys, Map<Long, Product> byId, DiscountRequest discount,
                             Long cashbackToSpend, PosSettings.Cashback cashback, Instant now) {
        try {
            List<LineInfo> infos = new ArrayList<>();
            List<PricedLine> lines = new ArrayList<>();
            for (LineKey k : keys) {
                Product p = byId.get(k.productId());
                if (p == null) throw new NotFoundException("Mahsulot topilmadi");
                ProductSizeEntry entry = null;
                if (!p.getSizeEntries().isEmpty()) {
                    if (k.sizeEntryId() == null) throw new BadRequestException("'" + p.getName() + "' uchun o'lchamni tanlang");
                    entry = p.getSizeEntries().stream().filter(e -> e.getId().equals(k.sizeEntryId())).findFirst()
                            .orElseThrow(() -> new NotFoundException("Bu mahsulotda bunday o'lcham yo'q"));
                } else if (k.sizeEntryId() != null) {
                    throw new BadRequestException("'" + p.getName() + "' o'lchamsiz mahsulot");
                }
                String title = p.getName() + (entry == null ? "" : " (" + entry.getSize() + ")");
                if (!p.isActive()) throw new BadRequestException("'" + title + "' arxivda — sotilmaydi");

                Money price = Money.of(p.getPrice());
                Money sale = PriceCalculator.salePrice(price, p.getDiscountPercent(),
                        p.getDiscountAmount() == null ? null : Money.of(p.getDiscountAmount()),
                        p.getDiscountStartsAt(), p.getDiscountEndsAt(), now);
                lines.add(new PricedLine(infos.size() + 1, p.getId(), p.getName(), p.getSku(), entry == null ? null : entry.getSize(),
                        k.qty(), price, sale));
                infos.add(new LineInfo(p, entry, k.qty(), entry != null ? entry.getQuantity() : p.getStockQuantity(), title,
                        p.getCostPrice() == null ? null : Money.of(p.getCostPrice()).tiyin()));
            }
            int maxDiscount = cashier.role() == PosRole.SUPER_ADMIN ? 100 : cashier.maxDiscountPercent();
            SaleQuote quote = SaleCalculator.calculate(lines, toDomain(discount), maxDiscount);

            Money balance = customerId == null ? Money.ZERO : Money.ofTiyin(ledger.balanceTiyin(customerId, now));
            Money byRule = cashback.spendEnabled() ? CashbackCalculator.maxSpendByRule(quote.total(), cashback.maxSpendPercent()) : Money.ZERO;
            Money maxSpendable = balance.compareTo(byRule) < 0 ? balance : byRule;

            Money spend = Money.ofTiyin(cashbackToSpend == null ? 0 : cashbackToSpend);
            if (spend.isNegative()) throw new BadRequestException("Cashback summasi manfiy bo'lishi mumkin emas");
            if (spend.isPositive()) {
                if (!cashback.spendEnabled()) throw new BadRequestException("Cashback bilan to'lash o'chirilgan");
                if (customerId == null) throw new BadRequestException("Cashback ishlatish uchun mijozni tanlang");
                if (spend.compareTo(balance) > 0) throw new BadRequestException("Cashback balansi yetarli emas. Balans: " + balance.formatted());
                if (spend.compareTo(byRule) > 0) {
                    throw new BadRequestException("Cashback bilan chekning ko'pi bilan " + cashback.maxSpendPercent()
                            + "% to'lanadi (" + byRule.formatted() + ")");
                }
            }
            Money amountDue = quote.total().minus(spend);
            Money earned = CashbackCalculator.earned(amountDue, cashback.percent());
            return new Prepared(infos, new Checkout(quote, spend, amountDue, earned, cashback.percent(), balance, maxSpendable));
        } catch (ArithmeticException e) {
            throw new BadRequestException("Summa juda katta");
        }
    }

    private static ManualDiscount toDomain(DiscountRequest d) {
        if (d == null) return ManualDiscount.none();
        return switch (d.type()) {
            case NONE -> ManualDiscount.none();
            case PERCENT -> ManualDiscount.percent(d.percent());
            case AMOUNT -> ManualDiscount.amount(Money.ofTiyin(d.amount()));
        };
    }

    /**
     * Qoidalar: Σ amount = to'lanadigan summa (aniq); har bir tur ko'pi bilan bir marta; aralash to'lov sozlama bilan;
     * tendered faqat naqdda va ≥ amount. Qaytim = tendered − amount (faqat naqddan).
     */
    static long validatePayments(List<PaymentRequest> payments, long due) {
        if (payments == null || payments.isEmpty()) {
            if (due == 0) return 0;
            throw new BadRequestException("To'lov turini tanlang");
        }
        Set<PaymentMethod> seen = EnumSet.noneOf(PaymentMethod.class);
        long sum = 0;
        long change = 0;
        for (PaymentRequest p : payments) {
            if (!seen.add(p.method())) throw new BadRequestException("Har bir to'lov turi bir marta ko'rsatiladi");
            if (p.amount() <= 0) throw new BadRequestException(p.method() + ": summa musbat bo'lishi kerak");
            if (p.tendered() != null) {
                if (p.method() != PaymentMethod.CASH) throw new BadRequestException("Qaytim faqat naqd to'lovda bo'ladi");
                if (p.tendered() < p.amount()) throw new BadRequestException("Mijoz bergan naqd pul yetarli emas");
                change = p.tendered() - p.amount();
            }
            sum = Math.addExact(sum, p.amount());
        }
        if (sum != due) {
            throw new BadRequestException("To'lovlar yig'indisi (" + Money.ofTiyin(sum).formatted()
                    + ") to'lanadigan summaga (" + Money.ofTiyin(due).formatted() + ") teng emas");
        }
        return change;
    }

    private static Map<String, Object> stockExtra(LineInfo li) {
        Map<String, Object> extra = new LinkedHashMap<>();
        extra.put("productId", li.product().getId());
        if (li.entry() != null) extra.put("sizeEntryId", li.entry().getId());
        extra.put("available", Math.max(0, li.available()));
        extra.put("requested", li.qty());
        return extra;
    }

    private static <T> List<T> nullToEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static QuoteResponse toQuoteResponse(Prepared p) {
        Checkout c = p.checkout();
        List<QuoteLineResponse> lines = new ArrayList<>();
        for (int i = 0; i < c.sale().lines().size(); i++) {
            QuoteLine l = c.sale().lines().get(i);
            LineInfo li = p.infos().get(i);
            lines.add(new QuoteLineResponse(li.product().getId(), li.entry() == null ? null : li.entry().getId(), l.name(), l.sku(),
                    l.sizeLabel(), l.qty(), l.unitPrice().tiyin(), l.unitSalePrice().tiyin(), l.lineSubtotal().tiyin(),
                    l.lineSiteDiscount().tiyin(), l.lineManualDiscount().tiyin(), l.lineTotal().tiyin(), Math.max(0, li.available())));
        }
        SaleQuote q = c.sale();
        return new QuoteResponse(lines, q.subtotal().tiyin(), q.siteDiscount().tiyin(), q.manualDiscount().tiyin(), q.total().tiyin(),
                c.cashbackSpent().tiyin(), c.amountDue().tiyin(), c.cashbackEarned().tiyin(),
                c.cashbackPercent().stripTrailingZeros().toPlainString(), c.customerBalance().tiyin(), c.maxSpendable().tiyin());
    }
}
