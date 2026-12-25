package fshmn.lab.server.db;

import fshmn.lab.model.EquipmentType;
import fshmn.lab.model.EquipmentUnit;
import fshmn.lab.model.Laboratory;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** Qasja në katalog: laboratorët, llojet e pajisjeve dhe njësitë fizike. */
public final class CatalogDao {

    private static final String LAB_SELECT = """
            SELECT l.id, l.name, l.building, l.room, l.description,
                   (SELECT COUNT(*) FROM equipment_types t WHERE t.lab_id = l.id) AS type_count
            FROM laboratories l
            """;

    private static final String TYPE_SELECT = """
            SELECT t.id, t.lab_id, l.name AS lab_name, t.name, t.category, t.description, t.max_loan_hours,
                   (SELECT COUNT(*) FROM equipment_units u WHERE u.type_id = t.id AND u.status <> 'RETIRED') AS total_units,
                   (SELECT COUNT(*) FROM equipment_units u WHERE u.type_id = t.id AND u.status IN ('AVAILABLE','ON_LOAN')) AS operational_units,
                   (SELECT COUNT(*) FROM equipment_units u WHERE u.type_id = t.id AND u.status = 'AVAILABLE') AS on_shelf_units
            FROM equipment_types t JOIN laboratories l ON l.id = t.lab_id
            """;

    private static final String UNIT_SELECT = """
            SELECT u.id, u.type_id, t.name AS type_name, u.inventory_code, u.serial_no, u.status,
                   u.phys_condition, u.acquired_on, u.notes
            FROM equipment_units u JOIN equipment_types t ON t.id = u.type_id
            """;

    // ------------------------------------------------------------ laboratorët

    public long insertLab(Connection c, String name, String building, String room, String description)
            throws SQLException {
        return Jdbc.insert(c, "INSERT INTO laboratories(name, building, room, description) VALUES (?,?,?,?)",
                name, building, room, description);
    }

    public List<Laboratory> listLabs(Connection c) throws SQLException {
        return Jdbc.query(c, LAB_SELECT + " ORDER BY l.name", CatalogDao::mapLab);
    }

    public Optional<Laboratory> findLab(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, LAB_SELECT + " WHERE l.id = ?", CatalogDao::mapLab, id);
    }

    public long countLabs(Connection c) throws SQLException {
        return Jdbc.count(c, "SELECT COUNT(*) FROM laboratories");
    }

    // ------------------------------------------------------------ llojet

    public long insertType(Connection c, long labId, String name, String category, String description,
                           int maxLoanHours) throws SQLException {
        return Jdbc.insert(c, "INSERT INTO equipment_types(lab_id, name, category, description, max_loan_hours) "
                + "VALUES (?,?,?,?,?)", labId, name, category, description, maxLoanHours);
    }

    public Optional<EquipmentType> findType(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, TYPE_SELECT + " WHERE t.id = ?", CatalogDao::mapType, id);
    }

    public List<EquipmentType> listTypes(Connection c, Long labId, String search) throws SQLException {
        StringBuilder sql = new StringBuilder(TYPE_SELECT).append(" WHERE 1=1");
        List<Object> params = new ArrayList<>();
        if (labId != null) {
            sql.append(" AND t.lab_id = ?");
            params.add(labId);
        }
        if (search != null && !search.isBlank()) {
            String like = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
            sql.append(" AND (LOWER(t.name) LIKE ? OR LOWER(t.category) LIKE ? OR LOWER(l.name) LIKE ?)");
            params.add(like);
            params.add(like);
            params.add(like);
        }
        sql.append(" ORDER BY l.name, t.name");
        return Jdbc.query(c, sql.toString(), CatalogDao::mapType, params.toArray());
    }

    // ------------------------------------------------------------ njësitë

    public long insertUnit(Connection c, long typeId, String inventoryCode, String serialNo, EquipmentUnit.Status status,
                           EquipmentUnit.Condition condition, LocalDate acquiredOn, String notes) throws SQLException {
        return Jdbc.insert(c, "INSERT INTO equipment_units(type_id, inventory_code, serial_no, status, phys_condition, "
                        + "acquired_on, notes) VALUES (?,?,?,?,?,?,?)",
                typeId, inventoryCode, serialNo, status, condition, acquiredOn, notes);
    }

    public Optional<EquipmentUnit> findUnit(Connection c, long id) throws SQLException {
        return Jdbc.queryOne(c, UNIT_SELECT + " WHERE u.id = ?", CatalogDao::mapUnit, id);
    }

    public List<EquipmentUnit> listUnits(Connection c, long typeId) throws SQLException {
        return Jdbc.query(c, UNIT_SELECT + " WHERE u.type_id = ? ORDER BY u.inventory_code", CatalogDao::mapUnit, typeId);
    }

    /** Përditësim i kushtëzuar (optimistic): ndryshon statusin vetëm nëse është ende 'expected'. */
    public boolean updateUnitStatus(Connection c, long unitId, EquipmentUnit.Status expected,
                                    EquipmentUnit.Status next) throws SQLException {
        return Jdbc.update(c, "UPDATE equipment_units SET status = ? WHERE id = ? AND status = ?",
                next, unitId, expected) == 1;
    }

    public boolean updateUnitStatusAndCondition(Connection c, long unitId, EquipmentUnit.Status expected,
                                                EquipmentUnit.Status next, EquipmentUnit.Condition condition)
            throws SQLException {
        return Jdbc.update(c, "UPDATE equipment_units SET status = ?, phys_condition = ? WHERE id = ? AND status = ?",
                next, condition, unitId, expected) == 1;
    }

    /** Numri i njësive në raft për çdo lloj — përdoret për inicializimin e semaforëve. */
    public Map<Long, Integer> onShelfCountByType(Connection c) throws SQLException {
        Map<Long, Integer> out = new LinkedHashMap<>();
        Jdbc.forEach(c, "SELECT t.id, (SELECT COUNT(*) FROM equipment_units u WHERE u.type_id = t.id "
                        + "AND u.status = 'AVAILABLE') AS n FROM equipment_types t",
                rs -> out.put(rs.getLong("id"), rs.getInt("n")));
        return out;
    }

    // ------------------------------------------------------------ mapping

    static Laboratory mapLab(ResultSet rs) throws SQLException {
        return new Laboratory(rs.getLong("id"), rs.getString("name"), rs.getString("building"), rs.getString("room"),
                rs.getString("description"), rs.getInt("type_count"));
    }

    static EquipmentType mapType(ResultSet rs) throws SQLException {
        return new EquipmentType(rs.getLong("id"), rs.getLong("lab_id"), rs.getString("lab_name"), rs.getString("name"),
                rs.getString("category"), rs.getString("description"), rs.getInt("max_loan_hours"),
                rs.getInt("total_units"), rs.getInt("operational_units"), rs.getInt("on_shelf_units"));
    }

    static EquipmentUnit mapUnit(ResultSet rs) throws SQLException {
        return new EquipmentUnit(rs.getLong("id"), rs.getLong("type_id"), rs.getString("type_name"),
                rs.getString("inventory_code"), rs.getString("serial_no"),
                EquipmentUnit.Status.valueOf(rs.getString("status")),
                EquipmentUnit.Condition.valueOf(rs.getString("phys_condition")),
                Jdbc.date(rs, "acquired_on"), rs.getString("notes"));
    }
}
