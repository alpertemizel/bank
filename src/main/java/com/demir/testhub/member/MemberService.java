package com.demir.testhub.member;

import com.demir.testhub.audit.AuditAction;
import com.demir.testhub.audit.AuditService;
import com.demir.testhub.audit.AuditTargetType;
import com.demir.testhub.common.NotFoundException;
import com.demir.testhub.user.AppUser;
import com.demir.testhub.user.AppUserRepository;
import com.demir.testhub.user.UserService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Bir API'nin üyeleri ve rolleri. API'nin var olduğunu ve yetkiyi AccessInterceptor denetler. */
@Service
@Transactional
public class MemberService {

    private final ProjectMemberRepository memberRepository;
    private final AppUserRepository userRepository;
    private final AuditService auditService;

    public MemberService(ProjectMemberRepository memberRepository, AppUserRepository userRepository,
                         AuditService auditService) {
        this.memberRepository = memberRepository;
        this.userRepository = userRepository;
        this.auditService = auditService;
    }

    @Transactional(readOnly = true)
    public List<MemberResponse> findAll(Long projectId) {
        List<ProjectMember> members = memberRepository.findAllByProjectId(projectId);
        Map<Long, AppUser> users = userRepository.findAllById(members.stream().map(ProjectMember::getUserId).toList())
                .stream().collect(Collectors.toMap(AppUser::getId, Function.identity()));
        return members.stream()
                .map(m -> toResponse(m, users.get(m.getUserId())))
                .sorted(Comparator.comparing(MemberResponse::username))
                .toList();
    }

    /** Üye yoksa ekler, varsa rolünü değiştirir. */
    public MemberResponse save(Long projectId, MemberRequest request) {
        String username = UserService.normalize(request.username());
        AppUser user = userRepository.findByUsername(username).filter(AppUser::isEnabled)
                .orElseThrow(() -> new NotFoundException("Kullanıcı bulunamadı: " + username
                        + ". Kullanıcıyı önce sistem yöneticisi oluşturmalı."));
        ProjectMember member = memberRepository.findById(new ProjectMember.Key(projectId, user.getId())).orElse(null);
        if (member == null) {
            member = memberRepository.save(new ProjectMember(projectId, user.getId(), request.role()));
            audit(AuditAction.CREATE, projectId, user, "Rol: " + request.role().label());
        } else if (member.getRole() != request.role()) {
            audit(AuditAction.UPDATE, projectId, user,
                    "Rol: " + member.getRole().label() + " → " + request.role().label());
            member.setRole(request.role());
        }
        return toResponse(member, user);
    }

    public void remove(Long projectId, Long userId) {
        ProjectMember member = memberRepository.findById(new ProjectMember.Key(projectId, userId))
                .orElseThrow(() -> new NotFoundException("Üye bulunamadı: " + userId));
        memberRepository.delete(member);
        audit(AuditAction.DELETE, projectId, userRepository.getReferenceById(userId),
                "Rol: " + member.getRole().label());
    }

    private void audit(AuditAction action, Long projectId, AppUser user, String details) {
        auditService.record(projectId, action, AuditTargetType.MEMBER, user.getId(), user.getUsername(), details);
    }

    private static MemberResponse toResponse(ProjectMember member, AppUser user) {
        return new MemberResponse(user.getId(), user.getUsername(), user.getDisplayName(), user.isEnabled(),
                member.getRole());
    }
}
