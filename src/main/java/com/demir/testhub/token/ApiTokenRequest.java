package com.demir.testhub.token;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param days kaç gün geçerli olacağı; süresiz anahtar yok */
public record ApiTokenRequest(@NotBlank @Size(max = 40) String name, @Min(1) @Max(365) int days) {
}
