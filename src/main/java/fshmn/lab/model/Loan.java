package fshmn.lab.model;

import fshmn.lab.common.JsonWritable;

import java.time.LocalDateTime;
import java.util.Map;

/** Huazim fizik i një njësie (nga marrja deri te kthimi). */
public record Loan(long id, Long reservationId, long unitId, String inventoryCode, long typeId, String typeName,
                   long userId, String username, Long issuedBy, LocalDateTime borrowedAt, LocalDateTime dueAt,
                   LocalDateTime returnedAt, EquipmentUnit.Condition returnCondition, String notes, Status status)
        implements JsonWritable {

    public enum Status { OPEN, OVERDUE, RETURNED }

    public boolean isOpen() {
        return status != Status.RETURNED;
    }

    @Override
    public Map<String, Object> toJsonMap() {
        return JsonWritable.fields("id", id, "reservationId", reservationId, "unitId", unitId,
                "inventoryCode", inventoryCode, "typeId", typeId, "type", typeName, "userId", userId,
                "username", username, "issuedBy", issuedBy, "borrowedAt", borrowedAt, "dueAt", dueAt,
                "returnedAt", returnedAt, "returnCondition", returnCondition, "notes", notes, "status", status);
    }
}
