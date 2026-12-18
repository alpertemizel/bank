package com.demir.testhub.history;

/** Çalıştırmayı kim başlattı? Veritabanına adıyla yazılır (run_record.triggered_by). */
public enum RunTrigger {
    /** Bir kullanıcı ekrandan ya da API'den çalıştırdı */
    MANUAL,
    /** Zamanlayıcı, bir zamanlamanın vakti gelince çalıştırdı (bkz. schedule paketi) */
    SCHEDULE,
    /** Bir CI işi (ör. GitLab pipeline'ı) çalıştırdı: POST .../run?trigger=CI (Faz 6b, bkz. ci/README.md) */
    CI
}
