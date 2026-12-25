package fshmn.lab.model;

import fshmn.lab.common.JsonWritable;

import java.time.LocalDate;
import java.util.Map;

/** Njësi fizike e një lloji pajisjeje, e identifikuar me kod inventari. */
public record EquipmentUnit(long id, long typeId, String typeName, String inventoryCode, String serialNo,
                            Status status, Condition condition, LocalDate acquiredOn, String notes)
        implements JsonWritable {

    /** Gjendja operative e njësisë. */
    public enum Status {
        /** Në raft, gati për huazim. */
        AVAILABLE,
        /** E huazuar te një përdorues. */
        ON_LOAN,
        /** Në riparim/kalibrim – nuk mund të rezervohet. */
        MAINTENANCE,
        /** E nxjerrë nga përdorimi përgjithmonë. */
        RETIRED
    }

    /** Gjendja fizike e njësisë. */
    public enum Condition { NEW, GOOD, FAIR, DAMAGED }

    @Override
    public Map<String, Object> toJsonMap() {
        return JsonWritable.fields("id", id, "typeId", typeId, "type", typeName, "inventoryCode", inventoryCode,
                "serialNo", serialNo, "status", status, "condition", condition, "acquiredOn", acquiredOn,
                "notes", notes);
    }
}
