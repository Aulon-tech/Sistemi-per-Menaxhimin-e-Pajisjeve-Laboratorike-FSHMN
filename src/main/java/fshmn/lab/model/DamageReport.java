package fshmn.lab.model;

import fshmn.lab.common.JsonWritable;

import java.time.LocalDateTime;
import java.util.Map;

/** Raport dëmtimi për një njësi. */
public record DamageReport(long id, long unitId, String inventoryCode, Long loanId, long reportedBy,
                           String reporter, String description, Severity severity, LocalDateTime reportedAt,
                           Status status) implements JsonWritable {

    public enum Severity { LOW, MEDIUM, HIGH }

    public enum Status { OPEN, IN_REPAIR, RESOLVED }

    @Override
    public Map<String, Object> toJsonMap() {
        return JsonWritable.fields("id", id, "unitId", unitId, "inventoryCode", inventoryCode, "loanId", loanId,
                "reportedBy", reportedBy, "reporter", reporter, "description", description, "severity", severity,
                "reportedAt", reportedAt, "status", status);
    }
}
