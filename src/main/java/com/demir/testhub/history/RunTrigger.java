package com.demir.testhub.history;

/** Çalıştırmayı kim başlattı? Veritabanına adıyla yazılır (run_record.triggered_by). */
public enum RunTrigger {
    /** Bir kullanıcı ekrandan ya da API'den çalıştırdı */
    MANUAL,
    /** Zamanlayıcı, bir zamanlamanın vakti gelince çalıştırdı (bkz. schedule paketi) */
    SCHEDULE
}
