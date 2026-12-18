package com.demir.testhub.history;

import com.demir.testhub.limits.Cancellation;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bu sunucuda şu an süren çalıştırmaların listesi (Faz 6a). Numarayla bulunur: "İptal" isteği iptal işaretine,
 * "durum ne?" isteği ilerlemeye buradan ulaşır.
 *
 * ConcurrentHashMap: birden çok thread'in aynı anda güvenle okuyup yazabildiği Map. Çalıştırmalar kendi
 * thread'lerinde eklenip çıkarken HTTP istekleri listeyi okur.
 *
 * Yalnızca bellekte: uygulama kapanınca liste de gider. Veritabanında "RUNNING" kalan kayıtlar açılışta "yarıda
 * kaldı" yapılır (bkz. RunLauncher). Tek sunucu varsayımı: TestHub birden çok kopya çalışacaksa (W6) iptal
 * isteğinin doğru kopyaya ulaşması için bu listenin veritabanına taşınması gerekir.
 *
 * RunLauncher ile RunHistoryService ayrı sınıflar ama ikisi de buna bakar; liste ayrı bir bean olduğu için
 * aralarında döngüsel bağımlılık oluşmaz (A, B'yi; B de A'yı isterse Spring ikisini de kuramaz).
 */
@Component
public class ActiveRuns {

    private final Map<Long, ActiveRun> runs = new ConcurrentHashMap<>();

    ActiveRun register(long runId, RunProgress progress) {
        ActiveRun run = new ActiveRun(runId, new Cancellation(), progress);
        runs.put(runId, run);
        return run;
    }

    void remove(long runId) {
        runs.remove(runId);
    }

    public Optional<ActiveRun> find(long runId) {
        return Optional.ofNullable(runs.get(runId));
    }

    /** Hepsinin iptalini ister (uygulama kapanırken). @return iptal istenen çalıştırma sayısı */
    int cancelAll(Cancellation.Cause cause) {
        int count = 0;
        for (ActiveRun run : runs.values()) {
            if (run.cancellation().cancel(cause)) {
                count++;
            }
        }
        return count;
    }

    public int size() {
        return runs.size();
    }
}
