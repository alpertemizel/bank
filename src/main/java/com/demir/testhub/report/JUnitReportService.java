package com.demir.testhub.report;

import com.demir.testhub.common.ConflictException;
import com.demir.testhub.history.RunDetailResponse;
import com.demir.testhub.history.RunHistoryService;
import com.demir.testhub.history.RunStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** Geçmişteki bir çalıştırmayı JUnit XML'e çevirir (Faz 6b). Rapor saklanmaz, istendikçe sonuçtan üretilir. */
@Service
public class JUnitReportService {

    private final RunHistoryService runHistoryService;
    private final JsonMapper jsonMapper;

    public JUnitReportService(RunHistoryService runHistoryService, JsonMapper jsonMapper) {
        this.runHistoryService = runHistoryService;
        this.jsonMapper = jsonMapper;
    }

    /**
     * @return UTF-8 XML
     * @throws com.demir.testhub.common.NotFoundException kayıt yoksa
     * @throws ConflictException çalıştırma hâlâ sürüyorsa: yarım bir rapor "geçti" sanılabilirdi
     */
    public byte[] report(Long runId) {
        RunDetailResponse detail = runHistoryService.findById(runId);
        if (detail.summary().status() == RunStatus.RUNNING) {
            throw new ConflictException("Çalıştırma #" + runId + " sürüyor; rapor bitince alınabilir.");
        }
        return JUnitXmlWriter.write(JUnitReportBuilder.build(detail.summary(),
                detail.result() == null ? null : jsonMapper.readTree(detail.result())));
    }
}
