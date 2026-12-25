package fshmn.lab.server;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.JsonWritable;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Log;
import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;
import fshmn.lab.model.DamageReport;
import fshmn.lab.model.EquipmentUnit;
import fshmn.lab.model.MaintenanceRecord;
import fshmn.lab.model.Role;
import fshmn.lab.server.security.Session;
import fshmn.lab.server.service.ServiceRegistry;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Router i kërkesave: autentikim (token) → autorizim (rol) → thirrje e shërbimit → përgjigje.
 * Është stateless dhe thread-safe: përdoret njëkohësisht nga të gjithë thread-et e RMI-së.
 */
public final class RequestDispatcher {
    private static final Set<Role> ALL = Collections.unmodifiableSet(EnumSet.allOf(Role.class));
    private static final Set<Role> STAFF = Collections.unmodifiableSet(EnumSet.of(Role.TECHNICIAN, Role.ADMIN));
    private static final Set<Role> ADMIN = Collections.unmodifiableSet(EnumSet.of(Role.ADMIN));

    @FunctionalInterface
    interface Handler {
        Object handle(RequestContext ctx, Message data);
    }

    private record Route(boolean authRequired, Set<Role> roles, Handler handler) {
    }

    private final Map<String, Route> routes = new HashMap<>();
    private final ServiceRegistry s;
    private final AtomicLong requestCount = new AtomicLong();
    private final AtomicLong errorCount = new AtomicLong();
    private volatile Supplier<Map<String, Object>> serverStats = Map::of;

    public RequestDispatcher(ServiceRegistry services) {
        this.s = services;
        registerRoutes();
    }

    void setServerStats(Supplier<Map<String, Object>> supplier) {
        this.serverStats = supplier;
    }

    public long requestCount() {
        return requestCount.get();
    }

    public long errorCount() {
        return errorCount.get();
    }

    /**
     * Marrësi i ngjarjeve: thirret pas çdo veprimi të suksesshëm që ndryshon gjendjen (rezervim, kthim…).
     * Shtresa RMI e përdor për t'u dërguar njoftime live (callback) klientëve të abonuar.
     */
    public interface EventSink {
        void onChange(String action, fshmn.lab.model.User actor, Object result);
    }

    private static final Set<String> MUTATING = Set.of(Protocol.RESERVE, Protocol.RESERVATION_CANCEL,
            Protocol.LOAN_CHECKOUT, Protocol.LOAN_WALKIN, Protocol.LOAN_RETURN, Protocol.DAMAGE_REPORT,
            Protocol.MAINT_START, Protocol.MAINT_COMPLETE, Protocol.UNIT_ADD, Protocol.UNIT_RETIRE,
            Protocol.TYPE_CREATE, Protocol.LAB_CREATE);

    private volatile EventSink eventSink;

    public void setEventSink(EventSink sink) {
        this.eventSink = sink;
    }

    /**
     * Pika e vetme e hyrjes për çdo thirrje të largët: autentikim (token) → autorizim (rol) → shërbimi.
     * Asnjëherë nuk hedh përjashtim; gabimet kthehen si {@code {ok:false, error:{code, message}}}.
     */
    public Message execute(Object id, String rawAction, String token, Message data, String remoteAddress) {
        requestCount.incrementAndGet();
        String action = "?";
        try {
            if (rawAction == null || rawAction.isBlank()) {
                throw LabException.badRequest("Mungon fusha 'action'");
            }
            action = rawAction.toUpperCase(Locale.ROOT);
            Route route = routes.get(action);
            if (route == null) {
                throw LabException.badRequest("Veprim i panjohur: " + action);
            }
            Session session = null;
            if (route.authRequired()) {
                session = s.sessions().validate(token);
                if (!route.roles().contains(session.user().role())) {
                    throw LabException.forbidden("Roli " + session.user().role().label()
                            + " nuk ka të drejtë për veprimin " + action);
                }
            }
            Object result = route.handler().handle(new RequestContext(session, remoteAddress),
                    data == null ? new Message() : data);
            EventSink sink = eventSink;
            if (sink != null && MUTATING.contains(action)) {
                try {
                    sink.onChange(action, session == null ? null : session.user(), result);
                } catch (RuntimeException e) {
                    Log.warn("Njoftimi i ngjarjes dështoi: %s", e.getMessage());
                }
            }
            return new Message().put("id", id).put("ok", true).put("data", result);
        } catch (LabException e) {
            errorCount.incrementAndGet();
            return error(id, e.code(), e.getMessage());
        } catch (RuntimeException e) {
            errorCount.incrementAndGet();
            Log.error("Gabim i papritur gjatë '" + action + "'", e);
            return error(id, ErrorCode.INTERNAL, "Gabim i brendshëm i serverit");
        }
    }

    static Message error(Object id, ErrorCode code, String message) {
        return new Message().put("id", id).put("ok", false)
                .put("error", JsonWritable.fields("code", code, "message", message));
    }

    private void route(String action, boolean auth, Set<Role> roles, Handler h) {
        routes.put(action, new Route(auth, roles, h));
    }

    private LocalDateTime now() {
        return LocalDateTime.now(s.clock());
    }

    private void registerRoutes() {
        // ---------------------------------------------------------------- sesioni
        route(Protocol.PING, false, ALL, (ctx, d) -> JsonWritable.fields("pong", true,
                "serverTime", now(), "version", Protocol.VERSION));
        route(Protocol.LOGIN, false, ALL, (ctx, d) -> {
            Session session = s.auth().login(d.requireString("username"), d.requireRaw("password"), ctx.remoteAddress());
            return JsonWritable.fields("token", session.token(), "user", session.user());
        });
        route(Protocol.LOGOUT, true, ALL, (ctx, d) -> {
            s.auth().logout(ctx.session());
            return JsonWritable.fields("loggedOut", true);
        });
        route(Protocol.WHOAMI, true, ALL, (ctx, d) -> ctx.user());
        route(Protocol.CHANGE_PASSWORD, true, ALL, (ctx, d) -> {
            s.auth().changePassword(ctx.user(), d.requireRaw("oldPassword"), d.requireRaw("newPassword"));
            return JsonWritable.fields("changed", true);
        });

        // ---------------------------------------------------------------- përdoruesit (admin)
        route(Protocol.USER_CREATE, true, ADMIN, (ctx, d) -> s.auth().createUser(ctx.user(),
                d.requireString("username"), d.requireString("fullName"), d.getString("email"),
                d.getEnum("role", Role.class, Role.USER), d.requireRaw("password")));
        route(Protocol.USER_LIST, true, ADMIN, (ctx, d) -> s.auth().listUsers());
        route(Protocol.USER_SET_ACTIVE, true, ADMIN, (ctx, d) ->
                s.auth().setActive(ctx.user(), d.requireLong("userId"), d.getBoolean("active", true)));

        // ---------------------------------------------------------------- katalogu
        route(Protocol.LAB_LIST, true, ALL, (ctx, d) -> s.catalog().listLabs());
        route(Protocol.LAB_CREATE, true, ADMIN, (ctx, d) -> s.catalog().createLab(ctx.user(),
                d.requireString("name"), d.getString("building"), d.getString("room"), d.getString("description")));
        route(Protocol.TYPE_LIST, true, ALL, (ctx, d) -> s.catalog().listTypes(d.getLong("labId"), d.getString("search")));
        route(Protocol.TYPE_GET, true, ALL, (ctx, d) -> s.catalog().typeDetails(d.requireLong("typeId")));
        route(Protocol.TYPE_CREATE, true, ADMIN, (ctx, d) -> {
            Integer hours = d.getInt("maxLoanHours");
            return s.catalog().createType(ctx.user(), d.requireLong("labId"), d.requireString("name"),
                    d.getString("category"), d.getString("description"), hours == null ? 72 : hours);
        });
        route(Protocol.UNIT_ADD, true, STAFF, (ctx, d) -> s.catalog().addUnit(ctx.user(), d.requireLong("typeId"),
                d.requireString("inventoryCode"), d.getString("serialNo"),
                d.getEnum("condition", EquipmentUnit.Condition.class, EquipmentUnit.Condition.NEW),
                d.getDate("acquiredOn"), d.getString("notes")));
        route(Protocol.UNIT_RETIRE, true, ADMIN, (ctx, d) ->
                s.catalog().retireUnit(ctx.user(), d.requireLong("unitId"), d.getString("reason")));
        route(Protocol.UNIT_HISTORY, true, STAFF, (ctx, d) -> s.maintenance().unitHistory(d.requireLong("unitId")));

        // ---------------------------------------------------------------- disponueshmëria & rezervimet
        route(Protocol.AVAILABILITY, true, ALL, (ctx, d) -> s.reservations().availability(d.requireLong("typeId"),
                d.requireDateTime("start"), d.requireDateTime("end")));
        route(Protocol.RESERVE, true, ALL, (ctx, d) -> s.reservations().reserve(ctx.user(), d.requireLong("typeId"),
                d.requireDateTime("start"), d.requireDateTime("end"), d.getString("purpose")));
        route(Protocol.RESERVATION_CANCEL, true, ALL, (ctx, d) ->
                s.reservations().cancel(ctx.user(), d.requireLong("reservationId")));
        route(Protocol.RESERVATION_MINE, true, ALL, (ctx, d) ->
                s.reservations().listForUser(ctx.user().id(), d.getBoolean("history", false)));
        route(Protocol.RESERVATION_ALL, true, STAFF, (ctx, d) -> s.reservations().listAll(d.getBoolean("history", false)));
        route(Protocol.RESERVATION_SCHEDULE, true, ALL, (ctx, d) -> {
            LocalDateTime from = d.getDateTime("from");
            LocalDateTime to = d.getDateTime("to");
            LocalDateTime f = from != null ? from : now().toLocalDate().atStartOfDay();
            return s.reservations().schedule(ctx.user(), d.requireLong("typeId"), f, to != null ? to : f.plusDays(7));
        });

        // ---------------------------------------------------------------- huazimet
        route(Protocol.LOAN_CHECKOUT, true, ALL, (ctx, d) -> s.loans().checkout(ctx.user(), d.requireLong("reservationId")));
        route(Protocol.LOAN_WALKIN, true, ALL, (ctx, d) -> {
            LocalDateTime due = d.getDateTime("dueAt");
            if (due == null) {
                Integer hours = d.getInt("hours");
                if (hours == null || hours < 1) {
                    throw LabException.badRequest("Jepni 'dueAt' ose 'hours' (>= 1)");
                }
                due = now().plusHours(hours);
            }
            return s.loans().walkIn(ctx.user(), d.requireLong("typeId"), due, d.getString("purpose"));
        });
        route(Protocol.LOAN_RETURN, true, ALL, (ctx, d) -> s.loans().returnLoan(ctx.user(), d.requireLong("loanId"),
                d.getEnum("condition", EquipmentUnit.Condition.class, EquipmentUnit.Condition.GOOD), d.getString("notes")));
        route(Protocol.LOAN_MINE, true, ALL, (ctx, d) ->
                s.loans().listForUser(ctx.user().id(), d.getBoolean("history", false)));
        route(Protocol.LOAN_OPEN, true, STAFF, (ctx, d) -> s.loans().listOpen());

        // ---------------------------------------------------------------- dëmtimet & mirëmbajtja
        route(Protocol.DAMAGE_REPORT, true, ALL, (ctx, d) -> s.maintenance().reportDamage(ctx.user(),
                d.requireLong("unitId"), d.requireString("description"),
                d.getEnum("severity", DamageReport.Severity.class, DamageReport.Severity.MEDIUM)));
        route(Protocol.DAMAGE_LIST, true, STAFF, (ctx, d) ->
                s.maintenance().listDamage(d.getEnum("status", DamageReport.Status.class, null)));
        route(Protocol.MAINT_START, true, STAFF, (ctx, d) -> s.maintenance().startMaintenance(ctx.user(),
                d.requireLong("unitId"), d.getEnum("kind", MaintenanceRecord.Kind.class, MaintenanceRecord.Kind.INSPECTION),
                d.getString("description"), d.getLong("damageReportId")));
        route(Protocol.MAINT_COMPLETE, true, STAFF, (ctx, d) -> s.maintenance().completeMaintenance(ctx.user(),
                d.requireLong("maintenanceId"),
                d.getEnum("outcome", MaintenanceRecord.Outcome.class, MaintenanceRecord.Outcome.REPAIRED),
                d.getEnum("condition", EquipmentUnit.Condition.class, EquipmentUnit.Condition.GOOD),
                d.getDouble("cost"), d.getString("result")));
        route(Protocol.MAINT_LIST, true, STAFF, (ctx, d) -> s.maintenance().listMaintenance(d.getBoolean("openOnly", false)));

        // ---------------------------------------------------------------- raportet
        route(Protocol.REPORT_INVENTORY, true, STAFF, (ctx, d) -> s.reports().inventory());
        route(Protocol.REPORT_USAGE, true, STAFF, (ctx, d) -> s.reports().usage(from(d), to(d)));
        route(Protocol.REPORT_MAINTENANCE, true, STAFF, (ctx, d) -> s.reports().maintenance(from(d), to(d)));
        route(Protocol.REPORT_TOP_USERS, true, STAFF, (ctx, d) -> {
            Integer limit = d.getInt("limit");
            return s.reports().topUsers(from(d), to(d), limit == null ? 10 : limit);
        });
        route(Protocol.REPORT_OVERDUE, true, STAFF, (ctx, d) -> s.reports().overdue());
        route(Protocol.AUDIT_LOG, true, ADMIN, (ctx, d) -> {
            Integer limit = d.getInt("limit");
            return s.reports().auditLog(limit == null ? 50 : limit);
        });
        route(Protocol.SERVER_STATS, true, ADMIN, (ctx, d) -> serverStats.get());
    }

    private LocalDateTime from(Message d) {
        LocalDateTime f = d.getDateTime("from");
        return f != null ? f : now().minusDays(30);
    }

    private LocalDateTime to(Message d) {
        LocalDateTime t = d.getDateTime("to");
        return t != null ? t : now().plusMinutes(1);
    }
}
