package com.demir.testhub.access;

/** Bir API'de (project) yapılabilecek işler, azdan çoğa. Roller bunlardan oluşur (bkz. ProjectRole). */
public enum Permission {
    /** Tanımları ve sonuçları görmek */
    VIEW,
    /** Var olan testi/seti/senaryoyu çalıştırmak, iptal etmek, yeniden çalıştırmak */
    RUN,
    /** Test, senaryo, set, zamanlama ve API tanımı eklemek/değiştirmek; Explorer'dan istek atmak */
    EDIT,
    /** Ortamları, kimlik bilgilerini ve üyeleri yönetmek; API'nin denetim kaydını görmek */
    MANAGE
}
