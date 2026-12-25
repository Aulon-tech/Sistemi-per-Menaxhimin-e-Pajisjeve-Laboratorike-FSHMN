package fshmn.lab.model;

/** Rolet e përdoruesve dhe niveli i autorizimit. */
public enum Role {
    /** Student ose staf akademik: shikon katalogun, rezervon, huazon, kthen, raporton dëmtime. */
    USER("Përdorues"),
    /** Teknik laboratori: lëshon/pranon pajisje, menaxhon mirëmbajtjen, sheh raportet. */
    TECHNICIAN("Teknik laboratori"),
    /** Administrator: të gjitha të drejtat + menaxhim i përdoruesve dhe katalogut. */
    ADMIN("Administrator");

    private final String label;

    Role(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean isStaff() {
        return this == TECHNICIAN || this == ADMIN;
    }
}
