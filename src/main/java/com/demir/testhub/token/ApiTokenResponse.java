package com.demir.testhub.token;

import java.time.Instant;

/** @param token anahtarın kendisi; YALNIZCA oluşturma yanıtında dolu, bir daha gösterilemez */
public record ApiTokenResponse(Long id, String name, String hint, Instant createdAt, Instant expiresAt,
                               Instant lastUsedAt, String token) {

    static ApiTokenResponse from(ApiToken entity, String token) {
        return new ApiTokenResponse(entity.getId(), entity.getName(), entity.getHint(), entity.getCreatedAt(),
                entity.getExpiresAt(), entity.getLastUsedAt(), token);
    }

    // Anahtar loglara düşmesin.
    @Override
    public String toString() {
        return "ApiTokenResponse[id=" + id + ", name=" + name + "]";
    }
}
