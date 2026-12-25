package fshmn.lab.server.rmi;

import fshmn.lab.common.Message;
import fshmn.lab.common.Protocol;
import fshmn.lab.model.User;

import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;

/** Ndërton ngjarjen (njoftimin live) me një përshkrim të lexueshëm në shqip. */
final class EventText {
    private EventText() {
    }

    static Map<String, Object> describe(String action, User actor, Object result, boolean withName) {
        Message r = plain(result);
        String who = actor == null ? "Sistemi" : withName ? actor.username() : "Dikush";
        String type = r.getString("type");
        String code = r.getString("inventoryCode");
        String what = type != null ? type : (code != null ? "njësia " + code : "një pajisje");
        String text = switch (action) {
            case Protocol.RESERVE -> who + " rezervoi " + what;
            case Protocol.RESERVATION_CANCEL -> who + " anuloi rezervimin për " + what + " – u lirua një vend";
            case Protocol.LOAN_CHECKOUT, Protocol.LOAN_WALKIN -> who + " mori " + what
                    + (code != null && type != null ? " (" + code + ")" : "");
            case Protocol.LOAN_RETURN -> who + " ktheu " + (code != null ? code : what);
            case Protocol.DAMAGE_REPORT -> who + " raportoi një dëmtim";
            case Protocol.MAINT_START -> "Një njësi u dërgua në mirëmbajtje";
            case Protocol.MAINT_COMPLETE -> "Një mirëmbajtje u përfundua";
            case Protocol.UNIT_ADD -> "U shtua njësia " + (code != null ? code : "e re") + " në inventar";
            case Protocol.UNIT_RETIRE -> "Një njësi u nxor nga përdorimi";
            case Protocol.TYPE_CREATE, Protocol.LAB_CREATE -> "U shtua " + (r.getString("name") != null
                    ? r.getString("name") : "një element i ri") + " në katalog";
            default -> who + " ndryshoi të dhënat";
        };
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("action", action);
        e.put("actor", actor == null || !withName ? null : actor.username());
        e.put("text", text);
        e.put("typeId", r.get("typeId"));
        e.put("at", LocalDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString());
        return e;
    }

    private static Message plain(Object result) {
        try {
            Message m = Message.parse(new Message().put("r", result).toJson()).getMessage("r");
            return m == null ? new Message() : m;
        } catch (RuntimeException e) {
            return new Message();
        }
    }
}
