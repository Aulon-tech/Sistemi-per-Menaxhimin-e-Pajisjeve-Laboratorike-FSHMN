package fshmn.lab.model;

import fshmn.lab.common.JsonWritable;

import java.time.LocalDateTime;
import java.util.Map;

/** Rezervim i një njësie për intervalin gjysmë të hapur [start, end). */
public record Reservation(long id, long userId, String username, long typeId, String typeName, long unitId,
                          String inventoryCode, LocalDateTime start, LocalDateTime end, Status status,
                          String purpose, LocalDateTime createdAt) implements JsonWritable {

    public enum Status {
        /** E konfirmuar, pajisja ende nuk është marrë. */
        ACTIVE,
        /** Pajisja është marrë (ekziston huazim i hapur). */
        IN_USE,
        /** Pajisja u kthye. */
        COMPLETED,
        /** U anulua nga përdoruesi/stafi ose automatikisht. */
        CANCELLED,
        /** Përdoruesi nuk erdhi ta marrë pajisjen (no-show). */
        EXPIRED
    }

    /** Dy intervale [a,b) dhe [c,d) mbivendosen nëse a &lt; d dhe c &lt; b. */
    public boolean overlaps(LocalDateTime otherStart, LocalDateTime otherEnd) {
        return start.isBefore(otherEnd) && otherStart.isBefore(end);
    }

    @Override
    public Map<String, Object> toJsonMap() {
        return JsonWritable.fields("id", id, "userId", userId, "username", username, "typeId", typeId,
                "type", typeName, "unitId", unitId, "inventoryCode", inventoryCode, "start", start, "end", end,
                "status", status, "purpose", purpose, "createdAt", createdAt);
    }
}
