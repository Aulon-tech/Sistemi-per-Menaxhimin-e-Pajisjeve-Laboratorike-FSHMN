package fshmn.lab.client;

import fshmn.lab.common.LabException;
import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;
import fshmn.lab.rmi.LabRemote;

import java.io.BufferedReader;
import java.io.Console;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.PrintStream;
import java.nio.charset.Charset;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Klienti interaktiv në konsolë për përdoruesit e laboratorëve (student, teknik, administrator).
 *
 * <pre>
 * java -cp ... fshmn.lab.client.ConsoleClient [host] [port]
 * </pre>
 */
public final class ConsoleClient {
    private static final DateTimeFormatter INPUT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    @FunctionalInterface
    private interface Action {
        void run() throws IOException;
    }

    private record MenuItem(String key, String label, int minLevel, Action action) {
    }

    private final RmiLabClient client;
    private final BufferedReader in;
    private final PrintStream out = System.out;
    private final List<MenuItem> menu = new ArrayList<>();
    private Message user;
    private int level; // 0 = USER, 1 = TECHNICIAN, 2 = ADMIN

    private ConsoleClient(RmiLabClient client, BufferedReader in) {
        this.client = client;
        this.in = in;
        buildMenu();
    }

    public static void main(String[] args) {
        String host = args.length > 0 && !args[0].startsWith("--") ? args[0] : "localhost";
        int port = args.length > 1 && !args[1].startsWith("--") ? Integer.parseInt(args[1]) : LabRemote.DEFAULT_PORT;
        Console console = interactiveConsole();
        Charset cs = console != null ? console.charset() : Charset.defaultCharset();
        BufferedReader reader = new BufferedReader(new InputStreamReader(System.in, cs));
        try (RmiLabClient client = new RmiLabClient(host, port)) {
            new ConsoleClient(client, reader).run();
        } catch (IOException e) {
            System.out.println("Nuk u arrit lidhja me serverin " + host + ":" + port + " – " + e.getMessage());
        }
    }

    // ================================================================== rrjedha kryesore

    private void run() throws IOException {
        out.println("==============================================================");
        out.println("   FSHMN – Sistemi për Menaxhimin e Pajisjeve Laboratorike");
        out.println("==============================================================");
        Message pong = client.callObject(Protocol.PING, null);
        out.println("U lidh me serverin (versioni " + pong.getString("version") + ", ora e serverit "
                + TablePrinter.format(pong.get("serverTime")) + ")");
        if (!login()) {
            return;
        }
        while (true) {
            printMenu();
            String choice = ask("Zgjedhja");
            if (choice == null || choice.equals("0")) {
                try {
                    client.logout();
                } catch (IOException | LabException ignored) {
                    // po dalim gjithsesi
                }
                out.println("Mirupafshim!");
                return;
            }
            MenuItem item = menu.stream().filter(m -> m.key().equals(choice) && m.minLevel() <= level)
                    .findFirst().orElse(null);
            if (item == null) {
                out.println("Zgjedhje e pavlefshme.");
                continue;
            }
            out.println();
            out.println("--- " + item.label() + " ---");
            try {
                item.action().run();
            } catch (LabException e) {
                out.println("[GABIM " + e.code() + "] " + e.getMessage());
                if (e.code() == fshmn.lab.common.ErrorCode.UNAUTHORIZED && !login()) {
                    return;
                }
            } catch (NumberFormatException e) {
                out.println("[GABIM] Vlerë numerike e pavlefshme.");
            }
            pause();
        }
    }

    private boolean login() throws IOException {
        for (int attempt = 1; attempt <= 5; attempt++) {
            out.println();
            String username = ask("Përdoruesi");
            if (username == null) {
                return false;
            }
            String password = askPassword("Fjalëkalimi");
            try {
                user = client.login(username, password);
                String role = user.getString("role");
                level = "ADMIN".equals(role) ? 2 : "TECHNICIAN".equals(role) ? 1 : 0;
                out.println("Mirë se erdhët, " + user.getString("fullName") + " (" + role + ")");
                return true;
            } catch (LabException e) {
                out.println("[GABIM] " + e.getMessage());
            }
        }
        out.println("Shumë tentime. Programi po mbyllet.");
        return false;
    }

    private void buildMenu() {
        // --- të gjithë përdoruesit
        add("1", "Katalogu i pajisjeve", 0, this::catalog);
        add("2", "Detajet e një lloji (njësitë)", 0, this::typeDetails);
        add("3", "Kontrollo disponueshmërinë / orarin", 0, this::availability);
        add("4", "Rezervo pajisje", 0, this::reserve);
        add("5", "Rezervimet e mia", 0, this::myReservations);
        add("6", "Anulo rezervim", 0, this::cancelReservation);
        add("7", "Merr pajisjen e rezervuar (huazim)", 0, this::checkout);
        add("8", "Huazim i menjëhershëm (pa rezervim)", 0, this::walkIn);
        add("9", "Huazimet e mia", 0, this::myLoans);
        add("10", "Kthe pajisjen", 0, this::returnLoan);
        add("11", "Raporto dëmtim", 0, this::reportDamage);
        add("12", "Ndrysho fjalëkalimin", 0, this::changePassword);
        // --- teknik + admin
        add("20", "Huazimet e hapura", 1, this::openLoans);
        add("21", "Shto njësi në inventar", 1, this::addUnit);
        add("22", "Fillo mirëmbajtje", 1, this::startMaintenance);
        add("23", "Përfundo mirëmbajtje", 1, this::completeMaintenance);
        add("24", "Lista e mirëmbajtjeve", 1, this::listMaintenance);
        add("25", "Raportet e dëmtimeve", 1, this::listDamage);
        add("26", "Historiku i një njësie", 1, this::unitHistory);
        add("27", "RAPORTET (përdorimi, inventari, …)", 1, this::reports);
        add("28", "Rezervimet e të gjithë përdoruesve", 1, this::allReservations);
        // --- admin
        add("30", "Shto laborator", 2, this::addLab);
        add("31", "Shto lloj pajisjeje", 2, this::addType);
        add("32", "Krijo përdorues", 2, this::createUser);
        add("33", "Lista e përdoruesve", 2, this::listUsers);
        add("34", "Nxirr njësi nga përdorimi", 2, this::retireUnit);
        add("35", "Statistikat e serverit (thread-e, lock-e, semaforë)", 2, this::serverStats);
        add("36", "Regjistri i auditimit", 2, this::auditLog);
    }

    private void add(String key, String label, int minLevel, Action action) {
        menu.add(new MenuItem(key, label, minLevel, action));
    }

    private void printMenu() {
        out.println();
        out.println("================ MENYJA (" + user.getString("username") + ") ================");
        String[] sections = {"Përdoruesi", "Teknik laboratori", "Administrator"};
        for (int lvl = 0; lvl <= level; lvl++) {
            out.println(" [" + sections[lvl] + "]");
            for (MenuItem m : menu) {
                if (m.minLevel() == lvl) {
                    out.printf("  %3s. %s%n", m.key(), m.label());
                }
            }
        }
        out.println("    0. Dil");
    }

    // ================================================================== veprimet: përdoruesi

    private void catalog() throws IOException {
        out.println("Laboratorët:");
        TablePrinter.print(out, client.callList(Protocol.LAB_LIST, null),
                new String[]{"id", "name", "building", "room", "typeCount"},
                new String[]{"ID", "Laboratori", "Ndërtesa", "Salla", "Lloje"});
        String search = ask("Kërko pajisje (Enter për të gjitha)");
        out.println("Pajisjet:");
        TablePrinter.print(out, client.callList(Protocol.TYPE_LIST, Message.of("search", search)),
                new String[]{"id", "lab", "name", "category", "operationalUnits", "onShelfUnits", "maxLoanHours"},
                new String[]{"ID", "Laboratori", "Pajisja", "Kategoria", "Operative", "Në raft", "Max orë"});
    }

    private void typeDetails() throws IOException {
        Message r = client.callObject(Protocol.TYPE_GET, Message.of("typeId", askLong("ID e llojit")));
        Message t = r.getMessage("type");
        out.println(t.getString("name") + " – " + t.getString("lab"));
        out.println("Përshkrimi: " + TablePrinter.format(t.get("description")));
        out.println("Njësi operative: " + t.get("operationalUnits") + " | në raft tani: " + t.get("onShelfUnits")
                + " | leje semafori: " + r.get("semaphorePermits"));
        TablePrinter.print(out, r.getMessageList("units"),
                new String[]{"id", "inventoryCode", "status", "condition", "serialNo", "acquiredOn"},
                new String[]{"ID", "Kodi", "Statusi", "Gjendja", "Nr. serik", "Blerë më"});
    }

    private void availability() throws IOException {
        long typeId = askLong("ID e llojit");
        String start = askDateTime("Fillimi", defaultStart());
        String end = askDateTime("Mbarimi", plusHours(start, 2));
        Message a = client.callObject(Protocol.AVAILABILITY, Message.of("typeId", typeId, "start", start, "end", end));
        out.printf("%s: %s njësi të lira nga %s operative (në raft tani: %s) → %s%n", a.getString("type"),
                a.get("freeUnits"), a.get("operationalUnits"), a.get("onShelfNow"),
                a.getBoolean("available", false) ? "E DISPONUESHME" : "E PADISPONUESHME");
        out.println("Orari i zënies (7 ditët nga fillimi):");
        TablePrinter.print(out, client.callList(Protocol.RESERVATION_SCHEDULE,
                        Message.of("typeId", typeId, "from", start.substring(0, 10) + " 00:00")),
                new String[]{"inventoryCode", "start", "end", "status", "username"},
                new String[]{"Njësia", "Nga", "Deri", "Statusi", "Përdoruesi"});
    }

    private void reserve() throws IOException {
        long typeId = askLong("ID e llojit");
        String start = askDateTime("Fillimi", defaultStart());
        String end = askDateTime("Mbarimi", plusHours(start, 2));
        String purpose = ask("Qëllimi (opsional)");
        Message r = client.callObject(Protocol.RESERVE,
                Message.of("typeId", typeId, "start", start, "end", end, "purpose", purpose));
        out.printf("[OK] Rezervimi #%s u krijua: %s (njësia %s) %s – %s%n", r.get("id"), r.getString("type"),
                r.getString("inventoryCode"), TablePrinter.format(r.get("start")), TablePrinter.format(r.get("end")));
    }

    private void myReservations() throws IOException {
        boolean history = yes(ask("Përfshi historikun? (po/jo)"));
        TablePrinter.print(out, client.callList(Protocol.RESERVATION_MINE, Message.of("history", history)),
                new String[]{"id", "type", "inventoryCode", "start", "end", "status", "purpose"},
                new String[]{"ID", "Pajisja", "Njësia", "Nga", "Deri", "Statusi", "Qëllimi"});
    }

    private void cancelReservation() throws IOException {
        Message r = client.callObject(Protocol.RESERVATION_CANCEL, Message.of("reservationId", askLong("ID e rezervimit")));
        out.println("[OK] Rezervimi #" + r.get("id") + " u anulua.");
    }

    private void checkout() throws IOException {
        Message l = client.callObject(Protocol.LOAN_CHECKOUT, Message.of("reservationId", askLong("ID e rezervimit")));
        printLoan(l);
    }

    private void walkIn() throws IOException {
        long typeId = askLong("ID e llojit");
        long hours = askLong("Për sa orë?");
        Message l = client.callObject(Protocol.LOAN_WALKIN, Message.of("typeId", typeId, "hours", hours));
        printLoan(l);
    }

    private void printLoan(Message l) {
        out.printf("[OK] Huazimi #%s: merrni njësinë %s (%s). Afati i kthimit: %s%n", l.get("id"),
                l.getString("inventoryCode"), l.getString("type"), TablePrinter.format(l.get("dueAt")));
    }

    private void myLoans() throws IOException {
        boolean history = yes(ask("Përfshi historikun? (po/jo)"));
        TablePrinter.print(out, client.callList(Protocol.LOAN_MINE, Message.of("history", history)),
                new String[]{"id", "type", "inventoryCode", "borrowedAt", "dueAt", "returnedAt", "status"},
                new String[]{"ID", "Pajisja", "Njësia", "Marrë", "Afati", "Kthyer", "Statusi"});
    }

    private void returnLoan() throws IOException {
        long loanId = askLong("ID e huazimit");
        String cond = askOr("Gjendja (GOOD / FAIR / DAMAGED)", "GOOD");
        String notes = ask("Shënime (opsionale)");
        Message r = client.callObject(Protocol.LOAN_RETURN, Message.of("loanId", loanId, "condition", cond, "notes", notes));
        out.println("[OK] Pajisja " + r.getString("inventoryCode") + " u kthye. Statusi i njësisë: " + r.get("unitStatus"));
        if (r.getBoolean("late", false)) {
            out.println("     Kujdes: kthim me vonesë prej " + r.get("lateMinutes") + " minutash.");
        }
        if (r.has("damageReportId")) {
            out.println("     U hap raporti i dëmtimit #" + r.get("damageReportId") + " dhe mirëmbajtja #"
                    + r.get("maintenanceId") + ". Rezervime të zhvendosura: " + r.get("reservationsReassigned")
                    + ", të anuluara: " + r.get("reservationsCancelled"));
        }
    }

    private void reportDamage() throws IOException {
        long unitId = askLong("ID e njësisë");
        String desc = ask("Përshkrimi i dëmtimit");
        String sev = askOr("Rëndësia (LOW / MEDIUM / HIGH)", "MEDIUM");
        Message r = client.callObject(Protocol.DAMAGE_REPORT,
                Message.of("unitId", unitId, "description", desc, "severity", sev));
        out.println("[OK] Raporti i dëmtimit #" + r.get("damageReportId") + " u regjistrua."
                + (r.getBoolean("autoMaintenance", false) ? " Njësia u dërgua automatikisht në mirëmbajtje." : ""));
    }

    private void changePassword() throws IOException {
        String old = askPassword("Fjalëkalimi aktual");
        String nw = askPassword("Fjalëkalimi i ri (min 8, shkronja + shifra)");
        String again = askPassword("Përsërite fjalëkalimin e ri");
        if (!nw.equals(again)) {
            out.println("[GABIM] Fjalëkalimet nuk përputhen.");
            return;
        }
        client.call(Protocol.CHANGE_PASSWORD, Message.of("oldPassword", old, "newPassword", nw));
        out.println("[OK] Fjalëkalimi u ndryshua.");
    }

    // ================================================================== veprimet: tekniku

    private void allReservations() throws IOException {
        boolean history = yes(ask("Përfshi historikun? (po/jo)"));
        TablePrinter.print(out, client.callList(Protocol.RESERVATION_ALL, Message.of("history", history)),
                new String[]{"id", "username", "type", "inventoryCode", "start", "end", "status"},
                new String[]{"ID", "Përdoruesi", "Pajisja", "Njësia", "Nga", "Deri", "Statusi"});
    }

    private void openLoans() throws IOException {
        TablePrinter.print(out, client.callList(Protocol.LOAN_OPEN, null),
                new String[]{"id", "username", "type", "inventoryCode", "borrowedAt", "dueAt", "status"},
                new String[]{"ID", "Përdoruesi", "Pajisja", "Njësia", "Marrë", "Afati", "Statusi"});
    }

    private void addUnit() throws IOException {
        long typeId = askLong("ID e llojit");
        String code = ask("Kodi i inventarit (p.sh. BIO-MIK-003)");
        String serial = ask("Numri serik (opsional)");
        String cond = askOr("Gjendja (NEW / GOOD / FAIR)", "NEW");
        String acquired = ask("Data e blerjes yyyy-MM-dd (opsionale)");
        Message u = client.callObject(Protocol.UNIT_ADD, Message.of("typeId", typeId, "inventoryCode", code,
                "serialNo", serial, "condition", cond, "acquiredOn", acquired));
        out.println("[OK] Njësia " + u.getString("inventoryCode") + " (ID " + u.get("id") + ") u shtua në inventar.");
    }

    private void startMaintenance() throws IOException {
        long unitId = askLong("ID e njësisë");
        String kind = askOr("Lloji (REPAIR / CALIBRATION / INSPECTION / CLEANING)", "INSPECTION");
        String desc = ask("Përshkrimi");
        String dmg = ask("ID e raportit të dëmtimit (opsionale)");
        Message r = client.callObject(Protocol.MAINT_START, Message.of("unitId", unitId, "kind", kind,
                "description", desc, "damageReportId", dmg));
        out.println("[OK] Mirëmbajtja #" + r.getMessage("maintenance").get("id") + " filloi. Rezervime të zhvendosura: "
                + r.get("reservationsReassigned") + ", të anuluara: " + r.get("reservationsCancelled"));
    }

    private void completeMaintenance() throws IOException {
        long id = askLong("ID e mirëmbajtjes");
        String outcome = askOr("Rezultati (REPAIRED / UNREPAIRABLE)", "REPAIRED");
        String cond = askOr("Gjendja pas riparimit (NEW / GOOD / FAIR)", "GOOD");
        String cost = ask("Kostoja në € (opsionale)");
        String result = ask("Shënime");
        Message m = client.callObject(Protocol.MAINT_COMPLETE, Message.of("maintenanceId", id, "outcome", outcome,
                "condition", cond, "cost", cost, "result", result));
        out.println("[OK] Mirëmbajtja #" + m.get("id") + " u përfundua: " + m.getString("result"));
    }

    private void listMaintenance() throws IOException {
        boolean open = yes(ask("Vetëm të hapurat? (po/jo)"));
        TablePrinter.print(out, client.callList(Protocol.MAINT_LIST, Message.of("openOnly", open)),
                new String[]{"id", "inventoryCode", "kind", "status", "startedAt", "finishedAt", "cost", "technician", "result"},
                new String[]{"ID", "Njësia", "Lloji", "Statusi", "Filluar", "Përfunduar", "Kosto", "Tekniku", "Rezultati"});
    }

    private void listDamage() throws IOException {
        String status = ask("Statusi (OPEN / IN_REPAIR / RESOLVED, Enter = të gjitha)");
        TablePrinter.print(out, client.callList(Protocol.DAMAGE_LIST, Message.of("status", status)),
                new String[]{"id", "inventoryCode", "severity", "status", "reporter", "reportedAt", "description"},
                new String[]{"ID", "Njësia", "Rëndësia", "Statusi", "Raportuar nga", "Data", "Përshkrimi"});
    }

    private void unitHistory() throws IOException {
        Message h = client.callObject(Protocol.UNIT_HISTORY, Message.of("unitId", askLong("ID e njësisë")));
        Message u = h.getMessage("unit");
        out.println("Njësia " + u.getString("inventoryCode") + " (" + u.getString("type") + ") – statusi "
                + u.get("status") + ", gjendja " + u.get("condition"));
        out.println("Huazimet:");
        TablePrinter.print(out, h.getMessageList("loans"),
                new String[]{"id", "username", "borrowedAt", "dueAt", "returnedAt", "returnCondition"},
                new String[]{"ID", "Përdoruesi", "Marrë", "Afati", "Kthyer", "Gjendja"});
        out.println("Dëmtimet:");
        TablePrinter.print(out, h.getMessageList("damages"),
                new String[]{"id", "severity", "status", "reportedAt", "description"},
                new String[]{"ID", "Rëndësia", "Statusi", "Data", "Përshkrimi"});
        out.println("Mirëmbajtjet:");
        TablePrinter.print(out, h.getMessageList("maintenance"),
                new String[]{"id", "kind", "status", "startedAt", "finishedAt", "cost", "result"},
                new String[]{"ID", "Lloji", "Statusi", "Filluar", "Përfunduar", "Kosto", "Rezultati"});
    }

    private void reports() throws IOException {
        out.println("  1. Inventari (gjendja aktuale)");
        out.println("  2. Përdorimi i pajisjeve (shfrytëzimi %)");
        out.println("  3. Mirëmbajtja dhe dëmtimet");
        out.println("  4. Përdoruesit më aktivë");
        out.println("  5. Huazimet e vonuara");
        String c = ask("Raporti");
        String name;
        String[] keys;
        String[] headers;
        List<Message> rows;
        switch (c == null ? "" : c) {
            case "1" -> {
                name = "inventari";
                rows = client.callList(Protocol.REPORT_INVENTORY, null);
                keys = new String[]{"lab", "type", "available", "onLoan", "maintenance", "retired", "damaged", "semaphorePermits"};
                headers = new String[]{"Laboratori", "Pajisja", "Në raft", "Huazuar", "Mirëmbajtje", "Jashtë përd.", "Dëmtuar", "Leje sem."};
            }
            case "2", "3", "4" -> {
                String from = askDateTime("Nga data", LocalDateTime.now().minusDays(30).withHour(0).withMinute(0).format(INPUT));
                String to = askDateTime("Deri më", LocalDateTime.now().plusMinutes(1).format(INPUT));
                Message period = Message.of("from", from, "to", to);
                if (c.equals("2")) {
                    name = "perdorimi";
                    rows = client.callList(Protocol.REPORT_USAGE, period);
                    keys = new String[]{"lab", "type", "units", "reservations", "cancelled", "expired", "loans", "lateReturns", "hoursUsed", "utilizationPct"};
                    headers = new String[]{"Laboratori", "Pajisja", "Njësi", "Rezervime", "Anuluar", "Skaduar", "Huazime", "Vonesa", "Orë", "Shfrytëzim %"};
                } else if (c.equals("3")) {
                    name = "mirembajtja";
                    rows = client.callList(Protocol.REPORT_MAINTENANCE, period);
                    keys = new String[]{"type", "damages", "maintenances", "openNow", "totalCost"};
                    headers = new String[]{"Pajisja", "Dëmtime", "Mirëmbajtje", "Të hapura", "Kosto €"};
                } else {
                    name = "perdoruesit";
                    rows = client.callList(Protocol.REPORT_TOP_USERS, period.put("limit", 10));
                    keys = new String[]{"username", "fullName", "role", "reservations", "loans", "lateReturns", "damageReports"};
                    headers = new String[]{"Përdoruesi", "Emri", "Roli", "Rezervime", "Huazime", "Vonesa", "Dëmtime"};
                }
            }
            case "5" -> {
                name = "vonesat";
                rows = client.callList(Protocol.REPORT_OVERDUE, null);
                keys = new String[]{"loanId", "username", "type", "inventoryCode", "dueAt", "hoursLate"};
                headers = new String[]{"Huazimi", "Përdoruesi", "Pajisja", "Njësia", "Afati", "Orë vonesë"};
            }
            default -> {
                out.println("Zgjedhje e pavlefshme.");
                return;
            }
        }
        TablePrinter.print(out, rows, keys, headers);
        if (!rows.isEmpty() && yes(ask("Eksporto në CSV? (po/jo)"))) {
            Path p = TablePrinter.exportCsv(name, rows, keys, headers);
            out.println("[OK] U ruajt: " + p);
        }
    }

    // ================================================================== veprimet: administratori

    private void addLab() throws IOException {
        Message l = client.callObject(Protocol.LAB_CREATE, Message.of("name", ask("Emri"), "building", ask("Ndërtesa"),
                "room", ask("Salla"), "description", ask("Përshkrimi")));
        out.println("[OK] Laboratori u krijua me ID " + l.get("id"));
    }

    private void addType() throws IOException {
        long labId = askLong("ID e laboratorit");
        String name = ask("Emri i pajisjes");
        String cat = ask("Kategoria");
        String desc = ask("Përshkrimi");
        long hours = Long.parseLong(askOr("Kohëzgjatja maksimale e huazimit (orë)", "72"));
        Message t = client.callObject(Protocol.TYPE_CREATE, Message.of("labId", labId, "name", name, "category", cat,
                "description", desc, "maxLoanHours", hours));
        out.println("[OK] Lloji u krijua me ID " + t.get("id") + ". Shtoni njësi me opsionin 21.");
    }

    private void createUser() throws IOException {
        String username = ask("Përdoruesi");
        String name = ask("Emri i plotë");
        String email = ask("Email");
        String role = askOr("Roli (USER / TECHNICIAN / ADMIN)", "USER");
        String pw = askPassword("Fjalëkalimi fillestar");
        Message u = client.callObject(Protocol.USER_CREATE, Message.of("username", username, "fullName", name,
                "email", email, "role", role, "password", pw));
        out.println("[OK] Përdoruesi " + u.getString("username") + " u krijua (ID " + u.get("id") + ").");
    }

    private void listUsers() throws IOException {
        TablePrinter.print(out, client.callList(Protocol.USER_LIST, null),
                new String[]{"id", "username", "fullName", "role", "email", "active"},
                new String[]{"ID", "Përdoruesi", "Emri", "Roli", "Email", "Aktiv"});
    }

    private void retireUnit() throws IOException {
        long unitId = askLong("ID e njësisë");
        String reason = ask("Arsyeja");
        Message r = client.callObject(Protocol.UNIT_RETIRE, Message.of("unitId", unitId, "reason", reason));
        out.println("[OK] Njësia u nxor nga përdorimi. Rezervime të zhvendosura: " + r.get("reservationsReassigned")
                + ", të anuluara: " + r.get("reservationsCancelled"));
    }

    private void serverStats() throws IOException {
        Message s = client.callObject(Protocol.SERVER_STATS, null);
        s.asMap().forEach((k, v) -> out.printf("  %-24s %s%n", k, v));
    }

    private void auditLog() throws IOException {
        TablePrinter.print(out, client.callList(Protocol.AUDIT_LOG, Message.of("limit", 30)),
                new String[]{"id", "createdAt", "username", "action", "details"},
                new String[]{"ID", "Koha", "Përdoruesi", "Veprimi", "Detajet"});
    }

    // ================================================================== hyrja nga tastiera

    private String ask(String prompt) throws IOException {
        out.print(prompt + ": ");
        out.flush();
        String line = in.readLine();
        // PowerShell mund të shtojë BOM (U+FEFF) në fillim të hyrjes së ridrejtuar
        return line == null ? null : line.replace("﻿", "").trim();
    }

    private String askOr(String prompt, String def) throws IOException {
        String v = ask(prompt + " [" + def + "]");
        return v == null || v.isEmpty() ? def : v;
    }

    private long askLong(String prompt) throws IOException {
        while (true) {
            String v = ask(prompt);
            if (v == null) {
                throw new IOException("Hyrja u mbyll");
            }
            try {
                return Long.parseLong(v);
            } catch (NumberFormatException e) {
                out.println("  Ju lutem shkruani një numër.");
            }
        }
    }

    private String askDateTime(String prompt, String def) throws IOException {
        while (true) {
            String v = askOr(prompt + " (yyyy-MM-dd HH:mm)", def);
            try {
                return Protocol.format(Protocol.parseDateTime(v));
            } catch (LabException e) {
                out.println("  " + e.getMessage());
            }
        }
    }

    /**
     * Kthen konsolën vetëm nëse hyrja vjen vërtet nga terminali. Në Java 22+ System.console()
     * nuk është null edhe kur hyrja është e ridrejtuar (pipe), prandaj kontrollohet isTerminal().
     */
    private static Console interactiveConsole() {
        Console c = System.console();
        if (c == null) {
            return null;
        }
        try {
            Object terminal = Console.class.getMethod("isTerminal").invoke(c);
            return Boolean.TRUE.equals(terminal) ? c : null;
        } catch (ReflectiveOperationException e) {
            return c; // Java 17–21: System.console() != null do të thotë terminal
        }
    }

    private String askPassword(String prompt) throws IOException {
        Console console = interactiveConsole();
        if (console != null) {
            char[] pw = console.readPassword("%s: ", prompt);
            return pw == null ? "" : new String(pw);
        }
        String v = ask(prompt);
        return v == null ? "" : v;
    }

    private void pause() throws IOException {
        out.print("(Enter për të vazhduar)");
        out.flush();
        in.readLine();
    }

    private static boolean yes(String s) {
        return s != null && (s.equalsIgnoreCase("po") || s.equalsIgnoreCase("p") || s.equalsIgnoreCase("y")
                || s.equalsIgnoreCase("yes"));
    }

    private static String defaultStart() {
        return LocalDateTime.now().plusDays(1).withHour(10).withMinute(0).format(INPUT);
    }

    private static String plusHours(String isoStart, int hours) {
        return Protocol.parseDateTime(isoStart).plusHours(hours).format(INPUT);
    }
}
