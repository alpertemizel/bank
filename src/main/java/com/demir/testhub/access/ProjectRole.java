package com.demir.testhub.access;

/** Kullanıcının bir API'deki rolü. Veritabanına adıyla yazılır (project_member.role). */
public enum ProjectRole {
    VIEWER(Permission.VIEW, "İzleyici"),
    EDITOR(Permission.EDIT, "Editör"),
    ADMIN(Permission.MANAGE, "Yönetici");

    private final Permission highest;
    private final String label;

    ProjectRole(Permission highest, String label) {
        this.highest = highest;
        this.label = label;
    }

    /** Yetkiler sıralı: EDIT'i olanın RUN ve VIEW'ı da vardır. */
    public boolean allows(Permission permission) {
        return permission.compareTo(highest) <= 0;
    }

    public String label() {
        return label;
    }
}
