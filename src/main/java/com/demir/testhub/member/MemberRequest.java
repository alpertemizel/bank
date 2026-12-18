package com.demir.testhub.member;

import com.demir.testhub.access.ProjectRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Kullanıcı adı yazılarak eklenir: API yöneticisine bütün kullanıcıların listesini açmaya gerek kalmaz. */
public record MemberRequest(@NotBlank @Size(max = 50) String username, @NotNull ProjectRole role) {
}
