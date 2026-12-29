package com.portfolio.silver_lady_s.pos.customer;

import com.portfolio.silver_lady_s.exception.BadRequestException;
import com.portfolio.silver_lady_s.exception.ConflictException;
import com.portfolio.silver_lady_s.exception.NotFoundException;
import com.portfolio.silver_lady_s.pos.cashback.PosCashbackLedger;
import com.portfolio.silver_lady_s.pos.auth.PosActors;
import com.portfolio.silver_lady_s.pos.common.PosAuditRepository;
import com.portfolio.silver_lady_s.pos.common.PosTime;
import com.portfolio.silver_lady_s.pos.customer.PosCustomerDtos.CustomerRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Mijozlar bazasi. Audit jurnaliga shaxsiy ma'lumot (telefon, ism) yozilmaydi — faqat id.
 * Qoidalar kassa dasturidagi CustomerService bilan bir xil.
 */
@Service
@RequiredArgsConstructor
public class PosCustomerService {

    public static final int SEARCH_LIMIT = 50;
    public static final int MIN_ENDING_DIGITS = 4;
    private static final int MAX_NAME_LENGTH = 100;
    private static final int MAX_NOTE_LENGTH = 500;
    private static final LocalDate MIN_BIRTH_DATE = LocalDate.of(1900, 1, 1);

    private final PosCustomerRepository customers;
    private final PosActors actors;
    private final PosAuditRepository audit;
    private final PosCashbackLedger ledger;
    private final java.time.Clock posClock;

    public PosCustomer get(long actorId, long id) {
        actors.active(actorId);
        return customers.findById(id).orElseThrow(() -> new NotFoundException("Mijoz topilmadi"));
    }

    static final int CASHBACK_HISTORY_LIMIT = 500;

    /** Balans (muddati o'tmaganlar) va daftar tarixi; mijoz yo'q bo'lsa 404 */
    @Transactional(readOnly = true)
    public PosCustomerDtos.CashbackResponse cashback(long actorId, long id) {
        get(actorId, id);
        return new PosCustomerDtos.CashbackResponse(
                ledger.balanceTiyin(id, posClock.instant()),
                ledger.history(id, CASHBACK_HISTORY_LIMIT).stream()
                        .map(e -> new PosCustomerDtos.CashbackEntryResponse(e.id(), e.type(), e.amountTiyin(), e.receiptNo(),
                                e.expiresAt(), e.createdAt(), e.remainingTiyin()))
                        .toList());
    }

    public PosCustomer getByPhone(long actorId, String rawPhone) {
        actors.active(actorId);
        return customers.findByPhone(PosPhone.normalize(rawPhone)).orElseThrow(() -> new NotFoundException("Mijoz topilmadi"));
    }

    /** Raqamlardan iborat so'rov — telefon bo'lagi bo'yicha, aks holda ism bo'yicha; bo'sh so'rovda oxirgi qo'shilganlar */
    public List<PosCustomer> search(long actorId, String query) {
        actors.active(actorId);
        String q = query == null ? "" : query.trim();
        String digits = PosPhone.digitsOf(q);
        boolean byPhone = !q.isEmpty() && q.replaceAll("[\\s+()-]", "").equals(digits);
        return customers.search(byPhone ? digits : null, !byPhone && !q.isEmpty() ? q : null, SEARCH_LIMIT);
    }

    /** Oxirgi raqamlar (4 dan 8 gacha) bo'yicha: kassada mijozni telefonning oxirgi 4 raqami bilan topish */
    public List<PosCustomer> findByPhoneEnding(long actorId, String rawDigits) {
        actors.active(actorId);
        String digits = PosPhone.digitsOf(rawDigits);
        if (digits.length() < MIN_ENDING_DIGITS || digits.length() >= 9) {
            throw new BadRequestException("Telefonning oxirgi " + MIN_ENDING_DIGITS + " ta raqamini yoki to'liq raqamni yozing");
        }
        return customers.findByPhoneEnding(digits, SEARCH_LIMIT);
    }

    /** @return (mijoz, yangi yaratildimi) */
    @Transactional
    public Created create(long actorId, CustomerRequest req) {
        actors.active(actorId);
        if (req.uuid() != null) {
            var existing = customers.findByUuid(req.uuid());
            if (existing.isPresent()) return new Created(existing.get(), false); // takror yuborish
        }
        PosCustomerRepository.Row row = validate(req);
        if (customers.findByPhone(row.phone()).isPresent()) {
            throw new ConflictException("Bu telefon raqamli mijoz allaqachon mavjud");
        }
        long id = customers.insert(row, req.uuid(), actorId);
        audit.log(actorId, "CUSTOMER_CREATED", "customer", id, null);
        return new Created(customers.findById(id).orElseThrow(), true);
    }

    public record Created(PosCustomer customer, boolean created) {
    }

    @Transactional
    public PosCustomer update(long actorId, long id, CustomerRequest req) {
        actors.active(actorId);
        PosCustomer existing = customers.findById(id).orElseThrow(() -> new NotFoundException("Mijoz topilmadi"));
        PosCustomerRepository.Row row = validate(req);
        var samePhone = customers.findByPhone(row.phone());
        if (samePhone.isPresent() && samePhone.get().id() != id) {
            throw new ConflictException("Bu telefon raqami boshqa mijozga tegishli");
        }
        customers.update(id, row, actorId);
        audit.log(actorId, "CUSTOMER_UPDATED", "customer", id, existing.phone().equals(row.phone()) ? null : "phone changed");
        return customers.findById(id).orElseThrow();
    }

    // ── tekshiruv ────────────────────────────────────────────────────────────────────────────────────────────────
    private PosCustomerRepository.Row validate(CustomerRequest data) {
        Map<PosCustomerField, Boolean> required = new EnumMap<>(PosCustomerField.class);
        customers.findFieldRules().forEach(r -> required.put(r.field(), r.required()));

        String phone = PosPhone.normalize(data.phone());
        String fullName = blankToNull(data.fullName());
        String note = blankToNull(data.note());

        requireIfConfigured(required, PosCustomerField.FULL_NAME, fullName);
        requireIfConfigured(required, PosCustomerField.BIRTH_DATE, data.birthDate());
        requireIfConfigured(required, PosCustomerField.GENDER, data.gender());
        requireIfConfigured(required, PosCustomerField.NOTE, note);

        if (fullName != null && fullName.length() > MAX_NAME_LENGTH) {
            throw new BadRequestException("Ism-familiya " + MAX_NAME_LENGTH + " belgidan oshmasin");
        }
        if (note != null && note.length() > MAX_NOTE_LENGTH) {
            throw new BadRequestException("Izoh " + MAX_NOTE_LENGTH + " belgidan oshmasin");
        }
        if (data.birthDate() != null) {
            LocalDate today = LocalDate.now(PosTime.SHOP_ZONE);
            if (data.birthDate().isAfter(today) || data.birthDate().isBefore(MIN_BIRTH_DATE)) {
                throw new BadRequestException("Tug'ilgan sana noto'g'ri");
            }
        }
        return new PosCustomerRepository.Row(phone, fullName, data.birthDate(), data.gender(), note);
    }

    private static void requireIfConfigured(Map<PosCustomerField, Boolean> required, PosCustomerField field, Object value) {
        if (value == null && Boolean.TRUE.equals(required.get(field))) {
            throw new BadRequestException("'" + field.label() + "' maydoni majburiy");
        }
    }

    private static String blankToNull(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
