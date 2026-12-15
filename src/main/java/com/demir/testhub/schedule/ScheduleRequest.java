package com.demir.testhub.schedule;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

import java.util.Map;

/**
 * Zamanlama oluşturma/güncelleme: POST ya da PUT /api/schedules[/{id}]
 *
 * {"name": "Gece regresyonu", "suiteId": 4, "scenarioId": null, "environments": {"3": 7, "5": 12}, "cron": "0 0 2 * * *",
 *  "timeZone": "Europe/Istanbul", "variables": {"region": "tr"}, "enabled": true}
 *
 * @param suiteId    çalıştırılacak takım; scenarioId ile birlikte verilmez
 * @param scenarioId çalıştırılacak senaryo (V17); suiteId ile tam olarak biri dolu olmalı (değilse 400)
 * @param environments proje → ortam; takımdaki/senaryodaki her proje için bir ortam (bkz. MultiProjectRunRequest)
 * @param timeZone  boşsa testhub.schedule.default-time-zone
 * @param variables her çalıştırmada takıma verilen girdiler. Düz metin saklanır: sır KONMAZ
 *                  (token/şifre ortamın kimlik bilgisinde, şifreli durur).
 * @param enabled   boşsa açık
 */
public record ScheduleRequest(

        @NotBlank(message = "Zamanlama adı boş olamaz")
        @Size(max = 200, message = "Zamanlama adı en fazla 200 karakter olabilir")
        String name,

        Long suiteId,

        Long scenarioId,

        @NotNull(message = "Ortam seçilmeli")
        @Size(max = 50, message = "En fazla 50 API için ortam seçilebilir")
        Map<Long, Long> environments,

        @NotBlank(message = "Cron ifadesi boş olamaz")
        @Size(max = 100, message = "Cron ifadesi en fazla 100 karakter olabilir")
        String cron,

        @Size(max = 50, message = "Saat dilimi en fazla 50 karakter olabilir")
        String timeZone,

        @Size(max = 100, message = "En fazla 100 değişken verilebilir")
        Map<String, String> variables,

        Boolean enabled
) {

    public ScheduleRequest {
        variables = variables == null ? Map.of() : variables;
        enabled = enabled == null || enabled;
    }

    @Override
    public String toString() {
        return "ScheduleRequest[name=" + name + ", suiteId=" + suiteId + ", scenarioId=" + scenarioId + ", environments=" + environments
                + ", cron=" + cron + ", timeZone=" + timeZone + ", variables=" + variables.keySet()
                + ", enabled=" + enabled + "]";
    }
}
