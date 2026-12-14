package com.demir.testhub.schedule;

import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.List;

/**
 * Zamanlamalar projenin alt kaynağı: /api/projects/{projectId}/schedules
 * Cron önizlemesi projeden bağımsız: GET /api/schedules/preview?cron=0 0 2 * * *&timeZone=Europe/Istanbul
 *
 * Yollar farklı köklerde olduğu için sınıfta ortak @RequestMapping yok; her metot tam yolunu yazar.
 */
@RestController
public class ScheduleController {

    private static final String BASE = "/api/projects/{projectId}/schedules";

    private final ScheduleService scheduleService;

    public ScheduleController(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @GetMapping(BASE)
    public List<ScheduleResponse> list(@PathVariable Long projectId) {
        return scheduleService.findAll(projectId);
    }

    @GetMapping(BASE + "/{id}")
    public ScheduleResponse get(@PathVariable Long projectId, @PathVariable Long id) {
        return scheduleService.findById(projectId, id);
    }

    @PostMapping(BASE)
    public ResponseEntity<ScheduleResponse> create(@PathVariable Long projectId,
                                                   @Valid @RequestBody ScheduleRequest request) {
        ScheduleResponse created = scheduleService.create(projectId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping(BASE + "/{id}")
    public ScheduleResponse update(@PathVariable Long projectId, @PathVariable Long id,
                                   @Valid @RequestBody ScheduleRequest request) {
        return scheduleService.update(projectId, id, request);
    }

    @DeleteMapping(BASE + "/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long projectId, @PathVariable Long id) {
        scheduleService.delete(projectId, id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/api/schedules/preview")
    public CronPreviewResponse preview(@RequestParam String cron, @RequestParam(required = false) String timeZone) {
        return scheduleService.preview(cron, timeZone);
    }
}
