package com.demir.testhub.explorer;

import com.demir.testhub.environment.Environment;
import com.demir.testhub.environment.EnvironmentService;
import com.demir.testhub.execution.ExchangeView;
import com.demir.testhub.execution.RequestExecutor;
import com.demir.testhub.execution.RequestSpec;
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

    public ExplorerService(EnvironmentService environmentService, RequestExecutor requestExecutor) {
        this.environmentService = environmentService;
        this.requestExecutor = requestExecutor;
    }

    public ExchangeView send(Long projectId, ExplorerRequest request) {
        Environment environment = environmentService.getEnvironment(projectId, request.environmentId());
        RequestSpec spec = new RequestSpec(request.method(), request.path(), request.pathParams(),
                request.queryParams(), request.headers(), request.body());
        return ExchangeView.from(requestExecutor.execute(environment, spec, List.of()));
    }
}
