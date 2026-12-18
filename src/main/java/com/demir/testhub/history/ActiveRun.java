package com.demir.testhub.history;

import com.demir.testhub.limits.Cancellation;

/**
 * Şu an süren bir çalıştırma (Faz 6a): numarası, iptal işareti ve ilerlemesi. Yalnızca bellekte; ActiveRuns tutar.
 * Çalıştırma servisleri motoru bununla çalıştırır: iptal işaretini süre sınırına bağlar (RunLimiter.startDeadline),
 * her biten işte ilerlemeyi artırır.
 */
public record ActiveRun(long id, Cancellation cancellation, RunProgress progress) {
}
