package com.demir.testhub.schedule;

/** Bir zamanlamanın son çalışmasının sonucu. */
public enum ScheduleStatus {
    /** Takım çalıştı, tüm testler geçti */
    PASSED,
    /** Takım çalıştı, en az bir test kaldı (ya da süre sınırına takıldı) */
    FAILED,
    /** Takım hiç çalışamadı (ör. sınır dolu, takım boş, değişken geçersiz); neden lastMessage'da */
    ERROR
}
