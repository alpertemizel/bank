package com.demir.testhub.audit;

/** Denetim kaydındaki işlem türü. Veritabanına adıyla (ör. "CREDENTIAL_SET") yazılır. */
public enum AuditAction {
    CREATE,
    UPDATE,
    DELETE,
    /** OpenAPI tanımı yükleme */
    IMPORT,
    /** Ortama kimlik bilgisi (token/şifre/anahtar) kaydetme ya da değiştirme. Sırrın kendisi yazılmaz. */
    CREDENTIAL_SET,
    CREDENTIAL_DELETE,
    /** Test / senaryo / takım çalıştırma */
    RUN,
    /** Süren bir çalıştırmayı iptal etme (Faz 6a) */
    CANCEL,
    /** API Explorer'dan elle istek gönderme */
    SEND,
    /** Saklama süresi dolan kayıtların otomatik silinmesi (uygulamanın kendisi yapar) */
    PURGE,
    /** Giriş; hatalı denemeler de yazılır */
    LOGIN,
    LOGIN_FAILED,
    /** Kendi şifresini değiştirme ya da yöneticinin sıfırlaması */
    PASSWORD_CHANGE
}
