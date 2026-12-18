package com.demir.testhub.audit;

import com.demir.testhub.access.AccessService;
import com.demir.testhub.access.Permission;
import com.demir.testhub.common.BadRequestException;
import com.demir.testhub.common.ForbiddenException;
import com.demir.testhub.execution.CardDataMasker;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Denetim kaydı: yazma ve okuma.
 *
 * Transaction ile birlikte çalışması önemli: record() varsayılan @Transactional (REQUIRED) olduğu için
 * çağıran servisin transaction'ına KATILIR. Ör. EnvironmentService.update içinde çağrılınca ortamın
 * güncellenmesi ve denetim satırı ya birlikte kaydedilir ya birlikte geri alınır. Böylece
 * "değişiklik oldu ama kaydı yok" ya da "kaydı var ama değişiklik olmadı" durumu oluşmaz.
 * Başarısız işlemler (404, 409, 400) bu yüzden kayda geçmez: ortada yapılmış bir değişiklik yok.
 */
@Service
public class AuditService {

    public static final int DEFAULT_PAGE_SIZE = 50;
    public static final int MAX_PAGE_SIZE = 200;

    private static final int MAX_NAME_LENGTH = 200;
    private static final int MAX_DETAILS_LENGTH = 1000;
    private static final Sort NEWEST_FIRST = Sort.by(Sort.Order.desc("occurredAt"), Sort.Order.desc("id"));

    private final AuditEventRepository auditEventRepository;
    private final CurrentActor currentActor;
    private final AccessService accessService;

    public AuditService(AuditEventRepository auditEventRepository, CurrentActor currentActor,
                        AccessService accessService) {
        this.auditEventRepository = auditEventRepository;
        this.currentActor = currentActor;
        this.accessService = accessService;
    }

    /**
     * @param targetId   işlem yapılan kaydın kimliği; Explorer isteği gibi kalıcı olmayanlarda null
     * @param targetName kaydın o anki adı (sonradan silinse/yeniden adlandırılsa da kayıtta kalır)
     * @param details    kısa açıklama, null olabilir. Sır İÇERMEMELİ; kart verisi yine de maskelenir.
     */
    @Transactional
    public void record(Long projectId, AuditAction action, AuditTargetType targetType, Long targetId,
                       String targetName, String details) {
        save(currentActor.name(), projectId, action, targetType, targetId, targetName, details);
    }

    /**
     * Uygulamanın kendiliğinden yaptığı bir işlem (zamanlanmış görev). İşlemi yapan "sistem" yazılır;
     * ortada bir HTTP isteği ya da oturum açmış kullanıcı yoktur.
     */
    @Transactional
    public void recordSystem(Long projectId, AuditAction action, AuditTargetType targetType, Long targetId,
                             String targetName, String details) {
        save(CurrentActor.SYSTEM, projectId, action, targetType, targetId, targetName, details);
    }

    /** Giriş anında: oturum henüz yok, işlemi yapanın adı elle verilir. */
    @Transactional
    public void recordAs(String actor, AuditAction action, AuditTargetType targetType, Long targetId,
                         String targetName, String details) {
        save(actor, null, action, targetType, targetId, targetName, details);
    }

    private void save(String actor, Long projectId, AuditAction action, AuditTargetType targetType, Long targetId,
                      String targetName, String details) {
        auditEventRepository.save(new AuditEvent(Instant.now(), actor, projectId, action, targetType,
                targetId, truncate(targetName, MAX_NAME_LENGTH),
                // İkinci savunma hattı: çağıran unutsa bile kart numarası / CVV kayda düz yazılmasın.
                truncate(CardDataMasker.mask(details), MAX_DETAILS_LENGTH)));
    }

    /**
     * @param projectId null: tüm projeler (silinmiş olanlar dahil); yalnızca sistem yöneticisi. Verilirse o API'nin
     *                  yöneticisi de görebilir.
     */
    @Transactional(readOnly = true)
    public AuditPageResponse list(Long projectId, int page, int size) {
        if (projectId != null) {
            accessService.require(List.of(projectId), Permission.MANAGE);
        } else if (!accessService.user().admin()) {
            throw new ForbiddenException("Tüm denetim kaydını yalnızca sistem yöneticisi görebilir. "
                    + "Yöneticisi olduğunuz API'yi seçin.");
        }
        if (page < 0) {
            throw new BadRequestException("Sayfa numarası 0 ya da daha büyük olmalı");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new BadRequestException("Sayfa boyutu 1 ile " + MAX_PAGE_SIZE + " arasında olmalı");
        }
        Pageable pageable = PageRequest.of(page, size, NEWEST_FIRST);
        // Proje yoksa 404 VERMİYORUZ: silinmiş bir projenin kayıtlarını görmek de bu ekranın amacı.
        Page<AuditEvent> events = projectId == null
                ? auditEventRepository.findAll(pageable)
                : auditEventRepository.findAllByProjectId(projectId, pageable);
        return new AuditPageResponse(events.map(AuditEventResponse::from).getContent(), page, size,
                events.getTotalElements(), events.getTotalPages());
    }

    private static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max - 1) + "…";
    }
}
