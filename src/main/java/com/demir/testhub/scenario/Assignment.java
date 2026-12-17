package com.demir.testhub.scenario;

/**
 * "Değişken ata" adımında bir atama: formülün sonucu bu ada yazılır. Ör.
 *   {name: "beklenenBakiye", formula: "{{steps.once.bakiye}} - {{data.tutar}}"}
 *
 * Bir adımda birden çok atama olabilir; sırayla hesaplanır, sonraki atama öncekinin sonucunu {{ad}} ile kullanabilir.
 */
public record Assignment(String name, String formula) {
}
