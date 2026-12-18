package com.demir.testhub.member;

import com.demir.testhub.access.ProjectRole;

/** @param enabled false: hesabı kapatılmış; üyeliği duruyor ama giriş yapamaz */
public record MemberResponse(Long userId, String username, String displayName, boolean enabled, ProjectRole role) {
}
