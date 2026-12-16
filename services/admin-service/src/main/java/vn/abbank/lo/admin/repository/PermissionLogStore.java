package vn.abbank.lo.admin.repository;

import java.time.OffsetDateTime;
import java.util.List;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import vn.abbank.lo.admin.dto.PermissionLogEntry;

/** Append-only (the database refuses UPDATE/DELETE; see changelog admin-005). */
@Repository
public class PermissionLogStore {

  private final JdbcClient jdbc;

  public PermissionLogStore(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public void append(String actor, String target, String action, String role, String result, String reason) {
    jdbc.sql("INSERT INTO permission_change_log(actor, target_subject, action, role, result, reason) "
            + "VALUES (:actor, :target, :action, :role, :result, :reason)")
        .param("actor", actor).param("target", target).param("action", action).param("role", role)
        .param("result", result).param("reason", reason).update();
  }

  public List<PermissionLogEntry> newestFirst(int limit) {
    return jdbc.sql("SELECT id, actor, target_subject, action, role, result, reason, at FROM permission_change_log "
            + "ORDER BY id DESC LIMIT " + limit)
        .query((rs, i) -> new PermissionLogEntry(rs.getLong("id"), rs.getString("actor"),
            rs.getString("target_subject"), rs.getString("action"), rs.getString("role"), rs.getString("result"),
            rs.getString("reason"), rs.getObject("at", OffsetDateTime.class).toInstant())).list();
  }
}
