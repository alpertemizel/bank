package com.demir.testhub.dataset;

/**
 * Veri seti sütununun türü (V19). Değerler hep metin saklanır; tür, JSON gövdede nasıl yazılacağını belirler:
 *
 *   gövde: {"amount": "{{data.amount}}"}
 *   TEXT    → {"amount": "1000"}
 *   NUMBER  → {"amount": 1000}      boş hücre → null
 *   BOOLEAN → {"active": true}      boş hücre → null
 *
 * Kaydederken denetlenir: NUMBER sütunda "1.000" ya da "abc" olamaz, BOOLEAN sütunda yalnızca true/false.
 */
public enum ColumnType {
    TEXT, NUMBER, BOOLEAN
}
