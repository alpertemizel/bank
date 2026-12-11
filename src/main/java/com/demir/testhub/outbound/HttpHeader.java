package com.demir.testhub.outbound;

/**
 * Tek bir HTTP başlığı. Map yerine liste halinde tutuyoruz: HTTP'de aynı adlı başlık birden fazla
 * gelebilir (ör. iki ayrı Set-Cookie), Map bunlardan birini kaybederdi.
 */
public record HttpHeader(String name, String value) {
}
