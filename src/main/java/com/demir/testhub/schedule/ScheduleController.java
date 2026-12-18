package com.demir.testhub.schedule;

import com.demir.testhub.access.AccessTarget;
import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import com.demir.testhub.access.SignedIn;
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
 * Zamanlamalar projelerden bağımsız (V14): /api/schedules
 * Cron önizlemesi: GET /api/schedules/preview?cron=0 0 2 * * *&timeZone=Europe/Istanbul
 * ("preview" sabit bir yol; Spring onu "/{id}" kalıbından önce eşleştirir.)
 */
@RestController
@RequiresPermission(value = Permission.EDIT, on = AccessTarget.SCHEDULE)
public class ScheduleController {

    private static final String BASE = "/api/schedules";

    private final ScheduleService scheduleService;

    public ScheduleController(ScheduleService scheduleService) {
        this.scheduleService = scheduleService;
    }

    @SignedIn
    @GetMapping(BASE)
    public List<ScheduleResponse> list() {
        return scheduleService.findAll();
    }

    @RequiresPermission(value = Permission.VIEW, on = AccessTarget.SCHEDULE)
    @GetMapping(BASE + "/{id}")
    public ScheduleResponse get(@PathVariable Long id) {
        return scheduleService.findById(id);
    }

    @RequiresPermission(value = Permission.EDIT, on = AccessTarget.ANY_PROJECT)
    @PostMapping(BASE)
    public ResponseEntity<ScheduleResponse> create(@Valid @RequestBody ScheduleRequest request) {
        ScheduleResponse created = scheduleService.create(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.id())
                .toUri();
        return ResponseEntity.created(location).body(created);
    }

    @PutMapping(BASE + "/{id}")
    public ScheduleResponse update(@PathVariable Long id,
                                   @Valid @RequestBody ScheduleRequest request) {
        return scheduleService.update(id, request);
    }

    @DeleteMapping(BASE + "/{id}")
    public ResponseEntity<Void> delete(@PathVariable Long id) {
        scheduleService.delete(id);
        return ResponseEntity.noContent().build();
    }

    @SignedIn
    @GetMapping(BASE + "/preview")
    public CronPreviewResponse preview(@RequestParam String cron, @RequestParam(required = false) String timeZone) {
        return scheduleService.preview(cron, timeZone);
    }
}
