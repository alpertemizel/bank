package com.demir.testhub.access;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Yetki sorguları. Düz SQL: her istekte çalışır ve yalnızca numara gerekir; senaryoyu bütün adımlarıyla entity olarak
 * yüklemek gereksiz olurdu. Ayrıca bu paket scenario/suite/schedule paketlerine bağımlı olmaz (onlar buna bağımlı).
 */
@Repository
class AccessRepository {

    private static final String SCENARIO_PROJECTS = """
            SELECT tc.project_id FROM scenario_step st JOIN test_case tc ON tc.id = st.test_case_id
            WHERE st.scenario_id = %s
            """;
    private static final String SUITE_PROJECTS = """
            SELECT tc.project_id FROM test_suite_item i JOIN test_case tc ON tc.id = i.test_case_id
            WHERE i.suite_id = %s
            """;

    private final JdbcClient jdbc;

    AccessRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Kullanıcının rolleri: API numarası → rol. */
    Map<Long, ProjectRole> rolesOf(Long userId) {
        Map<Long, ProjectRole> roles = new HashMap<>();
        jdbc.sql("SELECT project_id, role FROM project_member WHERE user_id = :userId")
                .param("userId", userId)
                .query(rs -> {
                    roles.put(rs.getLong("project_id"), ProjectRole.valueOf(rs.getString("role")));
                });
        return roles;
    }

    /**
     * Kaydın dokunduğu API'ler.
     *
     * @return kayıt yoksa boş Optional; varsa ama hiçbir API'ye dokunmuyorsa (ör. API'si silinmiş çalıştırma) boş küme
     */
    Optional<Set<Long>> projectsOf(AccessTarget target, Long id) {
        return switch (target) {
            case PROJECT -> find("project", "SELECT id FROM project WHERE id = :id", id);
            case SCENARIO -> find("scenario", SCENARIO_PROJECTS.formatted(":id"), id);
            case SUITE -> find("test_suite", SUITE_PROJECTS.formatted(":id"), id);
            case SCHEDULE -> find("run_schedule",
                    "SELECT project_id FROM run_schedule_environment WHERE schedule_id = :id UNION "
                            + SCENARIO_PROJECTS.formatted("(SELECT scenario_id FROM run_schedule WHERE id = :id)")
                            + " UNION "
                            + SUITE_PROJECTS.formatted("(SELECT suite_id FROM run_schedule WHERE id = :id)"), id);
            case RUN -> find("run_record", "SELECT project_id FROM run_record_project WHERE run_id = :id", id);
            case DATASET -> find("dataset",
                    SCENARIO_PROJECTS.formatted("ANY (SELECT id FROM scenario WHERE dataset_id = :id)"), id);
            case ANY_PROJECT -> throw new IllegalArgumentException("ANY_PROJECT belirli bir kayıt göstermez");
        };
    }

    // table ve projectsSql yukarıdaki sabitlerden gelir, kullanıcıdan değil; SQL enjeksiyonu riski yok.
    private Optional<Set<Long>> find(String table, String projectsSql, Long id) {
        boolean exists = jdbc.sql("SELECT EXISTS (SELECT 1 FROM " + table + " WHERE id = :id)")
                .param("id", id).query(Boolean.class).single();
        return exists
                ? Optional.of(new HashSet<>(jdbc.sql(projectsSql).param("id", id).query(Long.class).list()))
                : Optional.empty();
    }
}
