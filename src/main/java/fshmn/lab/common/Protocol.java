package fshmn.lab.common;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

/**
 * Emrat e veprimeve që klienti i kërkon serverit dhe formati i datave.
 *
 * <p>Veprimet kryesore kanë metodë të tipizuar te {@link fshmn.lab.rmi.LabRemote}; të tjerat (raportet, administrimi)
 * dërgohen me {@code execute(token, veprimi, të dhënat)}.</p>
 */
public final class Protocol {
    public static final String VERSION = "2.0";

    private static final DateTimeFormatter WIRE = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    // --- Veprimet (actions) ---
    public static final String PING = "PING";
    public static final String LOGIN = "LOGIN";
    public static final String LOGOUT = "LOGOUT";
    public static final String WHOAMI = "WHOAMI";
    public static final String CHANGE_PASSWORD = "CHANGE_PASSWORD";
    public static final String USER_CREATE = "USER_CREATE";
    public static final String USER_LIST = "USER_LIST";
    public static final String USER_SET_ACTIVE = "USER_SET_ACTIVE";
    public static final String LAB_LIST = "LAB_LIST";
    public static final String LAB_CREATE = "LAB_CREATE";
    public static final String TYPE_LIST = "TYPE_LIST";
    public static final String TYPE_GET = "TYPE_GET";
    public static final String TYPE_CREATE = "TYPE_CREATE";
    public static final String UNIT_ADD = "UNIT_ADD";
    public static final String UNIT_RETIRE = "UNIT_RETIRE";
    public static final String UNIT_HISTORY = "UNIT_HISTORY";
    public static final String AVAILABILITY = "AVAILABILITY";
    public static final String RESERVE = "RESERVE";
    public static final String RESERVATION_CANCEL = "RESERVATION_CANCEL";
    public static final String RESERVATION_MINE = "RESERVATION_MINE";
    public static final String RESERVATION_ALL = "RESERVATION_ALL";
    public static final String RESERVATION_SCHEDULE = "RESERVATION_SCHEDULE";
    public static final String LOAN_CHECKOUT = "LOAN_CHECKOUT";
    public static final String LOAN_WALKIN = "LOAN_WALKIN";
    public static final String LOAN_RETURN = "LOAN_RETURN";
    public static final String LOAN_MINE = "LOAN_MINE";
    public static final String LOAN_OPEN = "LOAN_OPEN";
    public static final String DAMAGE_REPORT = "DAMAGE_REPORT";
    public static final String DAMAGE_LIST = "DAMAGE_LIST";
    public static final String MAINT_START = "MAINT_START";
    public static final String MAINT_COMPLETE = "MAINT_COMPLETE";
    public static final String MAINT_LIST = "MAINT_LIST";
    public static final String REPORT_INVENTORY = "REPORT_INVENTORY";
    public static final String REPORT_USAGE = "REPORT_USAGE";
    public static final String REPORT_MAINTENANCE = "REPORT_MAINTENANCE";
    public static final String REPORT_TOP_USERS = "REPORT_TOP_USERS";
    public static final String REPORT_OVERDUE = "REPORT_OVERDUE";
    public static final String SERVER_STATS = "SERVER_STATS";
    public static final String AUDIT_LOG = "AUDIT_LOG";

    private Protocol() {
    }

    public static String format(LocalDateTime t) {
        return t == null ? null : t.format(WIRE);
    }

    /** Pranon "2026-12-01T10:00", "2026-12-01 10:00" ose me sekonda. */
    public static LocalDateTime parseDateTime(String s) {
        if (s == null || s.isBlank()) {
            throw new LabException(ErrorCode.BAD_REQUEST, "Mungon data/ora");
        }
        String v = s.trim().replace(' ', 'T');
        try {
            return LocalDateTime.parse(v).truncatedTo(ChronoUnit.MINUTES);
        } catch (DateTimeParseException e) {
            throw new LabException(ErrorCode.BAD_REQUEST,
                    "Data/ora e pavlefshme: '" + s + "' (formati: yyyy-MM-dd HH:mm)");
        }
    }
}
