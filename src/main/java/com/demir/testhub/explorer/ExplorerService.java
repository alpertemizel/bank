package com.demir.testhub.explorer;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.execution.ExchangeView;
import com.demir.testhub.execution.RequestExecutor;
import com.demir.testhub.execution.RequestSpec;
import com.demir.testhub.limits.RunLimiter;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * API Explorer: kullanıcının elle oluşturduğu bir isteği seçili ortama gönderir, yanıtı maskeleyip döner.
 *
 * Asıl iş RequestExecutor'da (URL kurma, SSRF, kimlik bilgisi, gönderme); test motoru da onu kullanır.
 * Burada yalnızca ortamı bulup (proje + ortam eşleşmeli, değilse 404) sonucu ekran görünümüne çeviriyoruz.
 */
@Service
public class ExplorerService {

    private final EnvironmentService environmentService;
    private final RequestExecutor requestExecutor;
    private final AuditService auditService;
    private final RunLimiter runLimiter;

    public ExplorerService(EnvironmentService environmentService, RequestExecutor requestExecutor,
                           AuditService auditService, RunLimiter runLimiter) {
        this.environmentService = environmentService;
        this.requestExecutor = requestExecutor;
        this.auditService = auditService;
        this.runLimiter = runLimiter;
    }

    public ExchangeView send(Long projectId, ExplorerRequest request) {
        Environment environment = environmentService.getEnvironment(projectId, request.environmentId());
        RequestSpec spec = new RequestSpec(request.method(), request.path(), request.pathParams(),
                request.queryParams(), request.headers(), request.body());
        // Explorer istekleri çalıştırma geçmişine yazılmaz ama denetim kaydına yazılır: canlı bir servise
        // elle istek atmak denetlenmesi gereken bir işlem. Reddedilen istekler de (ör. SSRF engeli) kayda geçer.
        String requestLine = spec.method() + " " + spec.path();
        ExchangeView view;
        // Explorer isteği de bir çalıştırma gibi yer tutar. acquire() bilerek aşağıdaki try/catch'in DIŞINDA:
        // sınır doluysa 429 doğrudan kullanıcıya gider; istek hiç denenmediği için "gönderilemedi" diye
        // denetim kaydına yazılmaz.
        try (RunLimiter.Permit permit = runLimiter.acquire(projectId)) {
            try {
                view = ExchangeView.from(requestExecutor.execute(environment, spec, List.of()));
            } catch (RuntimeException e) {
                auditService.record(projectId, AuditAction.SEND, AuditTargetType.EXPLORER_REQUEST, null, requestLine,
                        "Ortam: " + environment.getName() + "; GÖNDERİLEMEDİ: " + e.getMessage());
                // throw: hatayı yuttuk sanılmasın; kullanıcı yine aynı hata yanıtını alır.
                throw e;
            }
        }
        // URL'nin maskeli hali (ExchangeView): sorgu parametresindeki sırlar ve kart numaraları görünmez.
        auditService.record(projectId, AuditAction.SEND, AuditTargetType.EXPLORER_REQUEST, null, requestLine,
                "Ortam: " + environment.getName() + "; " + view.method() + " " + view.url() + " → " + view.status());
        return view;
    }
}
