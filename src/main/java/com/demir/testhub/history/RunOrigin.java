package com.demir.testhub.history;

import com.demir.testhub.common.BadRequestException;

/**
 * Çalıştırmanın kökeni: kim başlattı ve (varsa) hangi çalıştırmanın tekrarı (Faz 6b).
 *
 * @param trigger kullanıcı, zamanlayıcı ya da CI
 * @param rerunOf tekrar edilen çalıştırmanın numarası; tekrar değilse null
 * @param partial test setinin yalnızca bir kısmı (kalan testler) çalışıyor
 */
public record RunOrigin(RunTrigger trigger, Long rerunOf, boolean partial) {

    public static final RunOrigin MANUAL = new RunOrigin(RunTrigger.MANUAL, null, false);
    public static final RunOrigin SCHEDULE = new RunOrigin(RunTrigger.SCHEDULE, null, false);

    /**
     * Çalıştırma isteğindeki ?trigger=... parametresinden. SCHEDULE dışarıdan verilemez: geçmişte ve denetim kaydında
     * "sistem başlattı" diye görünür, bunu yalnızca zamanlayıcının kendisi söyleyebilir.
     */
    public static RunOrigin requested(RunTrigger trigger) {
        if (trigger == RunTrigger.SCHEDULE) {
            throw new BadRequestException("trigger MANUAL ya da CI olabilir; SCHEDULE'ı yalnızca zamanlayıcı kullanır.");
        }
        return new RunOrigin(trigger, null, false);
    }

    /** Geçmişteki bir çalıştırmanın tekrarı. */
    public static RunOrigin rerun(long runId, boolean partial) {
        return new RunOrigin(RunTrigger.MANUAL, runId, partial);
    }
}
