package com.demir.testhub.access;

import java.util.Collection;
import java.util.List;
import java.util.Set;

/**
 * Kullanıcının görebildiği API'ler; listeleri süzmek için.
 *
 * Birden çok API'ye dokunan bir senaryo/set/çalıştırma ancak kullanıcı HEPSİNİ görebiliyorsa görünür: adımlarda öteki
 * API'lerin adresleri ve yanıtları da var.
 *
 * @param all sistem yöneticisi: süzme yok (silinmiş API'lerin kayıtları dahil)
 */
public record ProjectScope(boolean all, Set<Long> projectIds) {

    public boolean covers(Collection<Long> ids) {
        return all || (!ids.isEmpty() && projectIds.containsAll(ids));
    }

    /**
     * SQL'deki "IN (:visible)" için. Boş liste SQL'de yazılamaz; hiç API'si olmayan kullanıcı için hiçbir kayıtla
     * eşleşmeyen -1 verilir.
     */
    public Collection<Long> idsForQuery() {
        return projectIds.isEmpty() ? List.of(-1L) : projectIds;
    }
}
