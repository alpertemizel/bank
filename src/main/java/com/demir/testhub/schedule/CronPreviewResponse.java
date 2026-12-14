package com.demir.testhub.schedule;

import java.time.Instant;
import java.util.List;

/**
 * Cron önizlemesi: GET /api/schedules/preview?cron=...&timeZone=...
 * Kullanıcı kaydetmeden önce ifadenin ne zaman çalışacağını görsün diye.
 *
 * @param cron     saklanacak biçim (5 alanlı verildiyse başına saniye eklenmiş)
 * @param nextRuns sonraki çalışma anları (UTC; ekran kendi saat dilimine çevirir)
 */
public record CronPreviewResponse(String cron, String timeZone, List<Instant> nextRuns) {
}
