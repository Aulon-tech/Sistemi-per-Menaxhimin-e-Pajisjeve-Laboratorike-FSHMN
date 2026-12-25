package fshmn.lab.model;

import fshmn.lab.common.JsonWritable;

import java.util.Map;

/**
 * Lloj pajisjeje në katalog (p.sh. "Mikroskop optik").
 *
 * @param totalUnits       njësitë që nuk janë nxjerrë nga përdorimi
 * @param operationalUnits njësitë që mund të rezervohen (AVAILABLE + ON_LOAN)
 * @param onShelfUnits     njësitë fizikisht në raft tani (AVAILABLE)
 */
public record EquipmentType(long id, long labId, String labName, String name, String category, String description,
                            int maxLoanHours, int totalUnits, int operationalUnits, int onShelfUnits)
        implements JsonWritable {

    @Override
    public Map<String, Object> toJsonMap() {
        return JsonWritable.fields("id", id, "labId", labId, "lab", labName, "name", name, "category", category,
                "description", description, "maxLoanHours", maxLoanHours, "totalUnits", totalUnits,
                "operationalUnits", operationalUnits, "onShelfUnits", onShelfUnits);
    }
}
