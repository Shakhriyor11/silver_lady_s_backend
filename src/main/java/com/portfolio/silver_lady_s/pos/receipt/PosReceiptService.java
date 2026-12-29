package com.portfolio.silver_lady_s.pos.receipt;

import com.portfolio.silver_lady_s.exception.NotFoundException;
import com.portfolio.silver_lady_s.pos.auth.PosActors;
import com.portfolio.silver_lady_s.pos.common.PosAuditRepository;
import com.portfolio.silver_lady_s.pos.customer.PosCustomerRepository;
import com.portfolio.silver_lady_s.pos.receipt.PosReceiptDtos.CustomerView;
import com.portfolio.silver_lady_s.pos.receipt.PosReceiptDtos.PrintLogRequest;
import com.portfolio.silver_lady_s.pos.receipt.PosReceiptDtos.ReceiptResponse;
import com.portfolio.silver_lady_s.pos.sale.PosSaleRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;

/**
 * Chek ma'lumoti va chop etish jurnali. Chekni printerga kassa chiqaradi (printer o'sha kompyuterga ulangan); server faqat sotuv paytidagi
 * nusxani beradi va kim, qachon, qaysi printerda chop etganini yozib boradi (nusxa belgisi va audit uchun).
 */
@Service
@RequiredArgsConstructor
public class PosReceiptService {

    private final PosActors actors;
    private final PosSaleRepository sales;
    private final PosCustomerRepository customers;
    private final PosAuditRepository audit;
    private final JdbcClient jdbc;
    private final Clock posClock;

    @Transactional(readOnly = true)
    public ReceiptResponse receipt(long actorId, long saleId) {
        actors.active(actorId);
        String cashier = cashierName(saleId);
        var sale = sales.load(saleId, List.of());
        CustomerView customer = customers.findById(sale.customerId())
                .map(c -> new CustomerView(c.phone(), c.fullName(), c.birthDate(), c.gender(), c.note())).orElse(null);
        boolean printed = jdbc.sql("SELECT EXISTS (SELECT 1 FROM pos_receipt_prints WHERE sale_id = :id AND success)")
                .param("id", saleId).query(Boolean.class).single();
        return new ReceiptResponse(sale, cashier, customer, printed);
    }

    /** Chop etish urinishi (muvaffaqiyatli yoki yo'q) jurnalga yoziladi; nusxa chiqarilsa audit'ga ham */
    @Transactional
    public void logPrint(long actorId, long saleId, PrintLogRequest req) {
        actors.active(actorId);
        String receiptNo = jdbc.sql("SELECT receipt_no FROM pos_sales WHERE id = :id").param("id", saleId).query(String.class).optional()
                .orElseThrow(() -> new NotFoundException("Sotuv topilmadi"));
        jdbc.sql("""
                        INSERT INTO pos_receipt_prints (sale_id, copy, printer, success, error, printed_by, printed_at)
                        VALUES (:sale, :copy, :printer, :success, :error, :by, :at)""")
                .param("sale", saleId).param("copy", req.copy()).param("printer", req.printer().trim())
                .param("success", req.success()).param("error", req.error()).param("by", actorId)
                .param("at", Timestamp.from(posClock.instant()))
                .update();
        if (req.copy()) {
            audit.log(actorId, "RECEIPT_REPRINTED", "sale", saleId, "receipt=" + receiptNo + (req.success() ? "" : ", failed"));
        }
    }

    private String cashierName(long saleId) {
        return jdbc.sql("SELECT u.full_name FROM pos_sales s JOIN pos_users u ON u.id = s.cashier_id WHERE s.id = :id")
                .param("id", saleId).query(String.class).optional().orElseThrow(() -> new NotFoundException("Sotuv topilmadi"));
    }
}
