package com.demir.testhub.dashboard;

import com.demir.testhub.access.SignedIn;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Dashboard: /api/dashboard
 *
 * Projelerin altında değil, global (denetim kaydı gibi): varsayılan görünüm tüm projelerin özetidir.
 *
 *   GET /api/dashboard                                   → tüm projeler, son 30 gün
 *   GET /api/dashboard?projectId=3&days=7&tz=Europe/Istanbul
 *
 * tz: günlük grafiğin hangi saat dilimine göre günlere bölüneceği. Ekran tarayıcının saat dilimini gönderir;
 * verilmezse sunucunun saat dilimi kullanılır.
 */
@RestController
@SignedIn
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @GetMapping
    public DashboardResponse get(@RequestParam(required = false) Long projectId,
                                 @RequestParam(defaultValue = "" + DashboardService.DEFAULT_DAYS) int days,
                                 @RequestParam(required = false) String tz) {
        return dashboardService.get(projectId, days, tz);
    }
}
