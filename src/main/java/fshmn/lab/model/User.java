package fshmn.lab.model;

import fshmn.lab.common.JsonWritable;

import java.time.LocalDateTime;
import java.util.Map;

/** Përdorues i sistemit (pa hash-in e fjalëkalimit, i cili nuk del kurrë nga shtresa e të dhënave). */
public record User(long id, String username, String fullName, String email, Role role, boolean active,
                   LocalDateTime createdAt) implements JsonWritable {

    public boolean isStaff() {
        return role.isStaff();
    }

    @Override
    public Map<String, Object> toJsonMap() {
        return JsonWritable.fields("id", id, "username", username, "fullName", fullName, "email", email,
                "role", role, "active", active, "createdAt", createdAt);
    }
}
