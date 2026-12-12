package com.demir.testhub.outbound;

/**
 * Tek bir query parametresi (?ad=değer). Liste halinde tutulur: aynı parametre birden fazla kez
 * gelebilir (?status=A&status=B).
 */
public record QueryParam(String name, String value) {
}
