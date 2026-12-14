package com.demir.testhub.environment;

/**
 * OAuth2 token denemesinin sonucu: POST /api/projects/{p}/environments/{id}/credential/token-test
 *
 * @param maskedToken alınan token'ın maskeli hali ("****abcd"); token'ın kendisi hiçbir zaman dönmez
 * @param expiresIn   sunucunun bildirdiği ömür (saniye); bildirmediyse null
 * @param scope       sunucunun verdiği yetkiler; bildirmediyse null
 */
public record TokenTestResponse(String maskedToken, Long expiresIn, String scope) {
}
