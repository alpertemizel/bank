package com.demir.testhub.report;

import com.demir.testhub.access.AccessTarget;
import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;

/**
 * GET /api/runs/42/junit → çalıştırmanın JUnit XML raporu (dosya olarak iner). GitLab bunu "artifacts: reports: junit"
 * ile okuyup merge request'te gösterir.
 *
 * 404: kayıt yok. 409: çalıştırma hâlâ sürüyor.
 */
@RestController
@RequiresPermission(value = Permission.VIEW, on = AccessTarget.RUN)
public class JUnitReportController {

    private final JUnitReportService reportService;

    public JUnitReportController(JUnitReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping("/api/runs/{id}/junit")
    public ResponseEntity<byte[]> junit(@PathVariable Long id) {
        byte[] xml = reportService.report(id);
        // Content-Disposition: attachment → tarayıcı XML'i sayfada açmak yerine bu adla indirir.
        return ResponseEntity.ok()
                .contentType(new MediaType(MediaType.APPLICATION_XML, StandardCharsets.UTF_8))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        ContentDisposition.attachment().filename("testhub-run-" + id + ".xml").build().toString())
                .body(xml);
    }
}
