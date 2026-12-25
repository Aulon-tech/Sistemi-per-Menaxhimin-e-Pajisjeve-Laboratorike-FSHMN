package fshmn.lab;

import fshmn.lab.common.ErrorCode;
import fshmn.lab.common.Json;
import fshmn.lab.common.LabException;
import fshmn.lab.common.Message;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

@DisplayName("Protokolli: serializimi JSON")
class JsonTest {

    @Test
    @DisplayName("Serializim dhe parsim i strukturave të ndërthurura")
    void roundTrip() {
        Message m = Message.of("id", 7, "action", "RESERVE", "data",
                Map.of("typeId", 3, "tags", List.of("a", "b"), "ok", true), "nothing", null);
        Message back = Message.parse(m.toJson());
        assertEquals(7L, back.get("id"));
        assertEquals("RESERVE", back.getString("action"));
        assertEquals(3L, back.getMessage("data").getLong("typeId"));
        assertEquals(List.of("a", "b"), back.getMessage("data").get("tags"));
        assertNull(back.get("nothing"));
    }

    @Test
    @DisplayName("Karakteret shqipe dhe speciale ruhen saktë")
    void escapingAndUnicode() {
        String text = "Çelësi \"ë\" \\ rresht\ni ri\t– ok";
        assertEquals(text, Json.parse(Json.stringify(text)));
        assertEquals("ë", Json.parse("\"\\u00eb\""));
        assertEquals("\"2026-12-01T10:00\"", Json.stringify(LocalDateTime.of(2026, 12, 1, 10, 0)));
    }

    @Test
    @DisplayName("Hyrjet e pavlefshme refuzohen me BAD_REQUEST")
    void invalidInput() {
        for (String bad : new String[]{"{", "{\"a\":}", "[1,2", "\"pa mbyllje", "{\"a\":1}x", "tru", "{'a':1}", "[1,]"}) {
            LabException e = assertThrows(LabException.class, () -> Json.parse(bad), bad);
            assertEquals(ErrorCode.BAD_REQUEST, e.code());
        }
        assertThrows(LabException.class, () -> Message.parse("[1,2,3]"));
        assertThrows(LabException.class, () -> Json.parse("[".repeat(100) + "]".repeat(100)));
    }

    @Test
    @DisplayName("Lexuesit e tipizuar validojnë fushat")
    void typedGetters() {
        Message m = Message.parse("{\"n\":\"12\",\"bad\":\"abc\",\"t\":\"2026-12-01 10:00\",\"role\":\"admin\"}");
        assertEquals(12L, m.requireLong("n"));
        assertEquals(ErrorCode.BAD_REQUEST, assertThrows(LabException.class, () -> m.getLong("bad")).code());
        assertEquals(LocalDateTime.of(2026, 12, 1, 10, 0), m.requireDateTime("t"));
        assertEquals(fshmn.lab.model.Role.ADMIN, m.getEnum("role", fshmn.lab.model.Role.class, null));
        assertThrows(LabException.class, () -> m.requireString("mungon"));
    }
}
