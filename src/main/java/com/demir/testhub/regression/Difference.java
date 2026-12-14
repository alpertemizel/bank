package com.demir.testhub.regression;

/**
 * Tek bir fark.
 *
 * @param path     farkın yeri, ör. "$.data.status"; durum kodu farkında "status", düz metin gövdede "body"
 * @param expected referanstaki değer (JSON yazımıyla: metinler tırnaklı). ADDED'de null.
 * @param actual   yeni yanıttaki değer. MISSING'de null.
 */
public record Difference(DifferenceType type, String path, String expected, String actual) {
}
