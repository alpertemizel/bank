package com.demir.mockbank.transfer;

/**
 * Transferin yaşam döngüsü:
 *
 * <pre>
 * PENDING ──confirm──► PROCESSING ──(birkaç sn)──► SUCCESS ──cancel──► REVERSED
 *    │                     (para bu anda hareket eder)
 *    └──cancel──► CANCELLED
 * PENDING ──confirm, bakiye yetmedi──► FAILED
 * </pre>
 */
public enum TransferStatus {
    /** Oluşturuldu, onay bekliyor. Henüz para hareket etmedi. */
    PENDING,
    /** Onaylandı, para hesaptan düştü; banka işlemi tamamlıyor. */
    PROCESSING,
    /** Tamamlandı. */
    SUCCESS,
    /** Onaylanamadı (ör. onay anında bakiye yetmedi). Para hareket etmedi. */
    FAILED,
    /** Onaydan önce iptal edildi. Para hareket etmedi. */
    CANCELLED,
    /** Tamamlanmıştı, test ortamı için geri alındı: tutar ve masraf gönderene iade edildi. */
    REVERSED
}
