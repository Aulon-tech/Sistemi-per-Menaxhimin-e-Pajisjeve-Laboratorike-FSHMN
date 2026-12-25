package fshmn.lab.model;

import fshmn.lab.common.JsonWritable;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

/** Regjistrim mirëmbajtjeje (riparim, kalibrim, inspektim, pastrim). */
public record MaintenanceRecord(long id, long unitId, String inventoryCode, Long damageReportId, Kind kind,
                                String description, Long technicianId, String technician, LocalDateTime startedAt,
                                LocalDateTime finishedAt, BigDecimal cost, Status status, String result)
        implements JsonWritable {

    public enum Kind { REPAIR, CALIBRATION, INSPECTION, CLEANING }

    public enum Status { OPEN, DONE }

    /** Rezultati i përfundimit të mirëmbajtjes. */
    public enum Outcome {
        /** Njësia kthehet në përdorim. */
        REPAIRED,
        /** Njësia nuk riparohet dot dhe nxirret nga përdorimi. */
        UNREPAIRABLE
    }

    @Override
    public Map<String, Object> toJsonMap() {
        return JsonWritable.fields("id", id, "unitId", unitId, "inventoryCode", inventoryCode,
                "damageReportId", damageReportId, "kind", kind, "description", description,
                "technicianId", technicianId, "technician", technician, "startedAt", startedAt,
                "finishedAt", finishedAt, "cost", cost, "status", status, "result", result);
    }
}
