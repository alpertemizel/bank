package com.demir.testhub.member;

import com.demir.testhub.access.Permission;
import com.demir.testhub.access.RequiresPermission;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** API üyeleri: /api/projects/{projectId}/members. PUT hem ekler hem rol değiştirir. */
@RestController
@RequestMapping("/api/projects/{projectId}/members")
@RequiresPermission(Permission.MANAGE)
public class MemberController {

    private final MemberService memberService;

    public MemberController(MemberService memberService) {
        this.memberService = memberService;
    }

    @GetMapping
    public List<MemberResponse> list(@PathVariable Long projectId) {
        return memberService.findAll(projectId);
    }

    @PutMapping
    public MemberResponse save(@PathVariable Long projectId, @Valid @RequestBody MemberRequest request) {
        return memberService.save(projectId, request);
    }

    @DeleteMapping("/{userId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void remove(@PathVariable Long projectId, @PathVariable Long userId) {
        memberService.remove(projectId, userId);
    }
}
