package com.demir.testhub.dataset;

/** İçe aktarılan dosyanın biçimi. */
public enum DatasetFormat {
    /** İlk satır başlık (sütun adları), sonraki her satır bir veri satırı. Ayraç: , ; ya da sekme. */
    CSV,
    /** Nesnelerden oluşan dizi: [{"amount": 1000, "currency": "KGS"}, ...] */
    JSON
}
