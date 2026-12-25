package fshmn.lab.common;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Mbështjellës i një objekti JSON me lexues të tipizuar dhe validim.
 * Përdoret si për kërkesat/përgjigjet ashtu edhe për fushën "data".
 */
public final class Message implements JsonWritable {
    private final Map<String, Object> values;

    public Message() {
        this.values = new LinkedHashMap<>();
    }

    public static Message of(Object... keyValues) {
        return fromMap(JsonWritable.fields(keyValues));
    }

    public static Message parse(String json) {
        Object o = Json.parse(json);
        if (!(o instanceof Map<?, ?> m)) {
            throw new LabException(ErrorCode.BAD_REQUEST, "Mesazhi duhet të jetë objekt JSON");
        }
        return fromMap(m);
    }

    public static Message fromMap(Map<?, ?> map) {
        Message msg = new Message();
        map.forEach((k, v) -> msg.values.put(String.valueOf(k), v));
        return msg;
    }

    public Message put(String key, Object value) {
        values.put(key, value);
        return this;
    }

    public boolean has(String key) {
        return values.get(key) != null;
    }

    public Object get(String key) {
        return values.get(key);
    }

    public String getString(String key) {
        Object v = values.get(key);
        return v == null ? null : v.toString();
    }

    /** Lexon string të detyrueshëm, të shkurtuar nga hapësirat. */
    public String requireString(String key) {
        String v = getString(key);
        if (v == null || v.isBlank()) {
            throw missing(key);
        }
        return v.trim();
    }

    /** Lexon string të detyrueshëm pa e modifikuar (p.sh. fjalëkalime). */
    public String requireRaw(String key) {
        String v = getString(key);
        if (v == null || v.isEmpty()) {
            throw missing(key);
        }
        return v;
    }

    public Long getLong(String key) {
        Object v = values.get(key);
        if (v == null || (v instanceof String s && s.isBlank())) {
            return null;
        }
        if (v instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(v.toString().trim());
        } catch (NumberFormatException e) {
            throw new LabException(ErrorCode.BAD_REQUEST, "Fusha '" + key + "' duhet të jetë numër i plotë");
        }
    }

    public long requireLong(String key) {
        Long v = getLong(key);
        if (v == null) {
            throw missing(key);
        }
        return v;
    }

    public Integer getInt(String key) {
        Long v = getLong(key);
        if (v == null) {
            return null;
        }
        if (v > Integer.MAX_VALUE || v < Integer.MIN_VALUE) {
            throw new LabException(ErrorCode.BAD_REQUEST, "Fusha '" + key + "' është jashtë kufijve");
        }
        return v.intValue();
    }

    public Double getDouble(String key) {
        Object v = values.get(key);
        if (v == null || (v instanceof String s && s.isBlank())) {
            return null;
        }
        if (v instanceof Number n) {
            return n.doubleValue();
        }
        try {
            return Double.parseDouble(v.toString().trim().replace(',', '.'));
        } catch (NumberFormatException e) {
            throw new LabException(ErrorCode.BAD_REQUEST, "Fusha '" + key + "' duhet të jetë numër");
        }
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        Object v = values.get(key);
        if (v == null) {
            return defaultValue;
        }
        if (v instanceof Boolean b) {
            return b;
        }
        String s = v.toString().trim().toLowerCase(Locale.ROOT);
        return s.equals("true") || s.equals("po") || s.equals("1") || s.equals("yes");
    }

    public LocalDateTime getDateTime(String key) {
        String s = getString(key);
        return s == null || s.isBlank() ? null : Protocol.parseDateTime(s);
    }

    public LocalDateTime requireDateTime(String key) {
        LocalDateTime t = getDateTime(key);
        if (t == null) {
            throw missing(key);
        }
        return t;
    }

    public LocalDate getDate(String key) {
        String s = getString(key);
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(s.trim());
        } catch (DateTimeParseException e) {
            throw new LabException(ErrorCode.BAD_REQUEST, "Data e pavlefshme te '" + key + "' (formati yyyy-MM-dd)");
        }
    }

    public <E extends Enum<E>> E getEnum(String key, Class<E> type, E defaultValue) {
        String s = getString(key);
        if (s == null || s.isBlank()) {
            return defaultValue;
        }
        try {
            return Enum.valueOf(type, s.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new LabException(ErrorCode.BAD_REQUEST, "Vlerë e pavlefshme për '" + key + "': " + s
                    + ". Vlerat e lejuara: " + Arrays.toString(type.getEnumConstants()));
        }
    }

    public <E extends Enum<E>> E requireEnum(String key, Class<E> type) {
        E v = getEnum(key, type, null);
        if (v == null) {
            throw missing(key);
        }
        return v;
    }

    public Message getMessage(String key) {
        Object v = values.get(key);
        if (v == null) {
            return new Message();
        }
        if (v instanceof Message m) {
            return m;
        }
        if (v instanceof Map<?, ?> m) {
            return fromMap(m);
        }
        throw new LabException(ErrorCode.BAD_REQUEST, "Fusha '" + key + "' duhet të jetë objekt");
    }

    public List<Message> getMessageList(String key) {
        Object v = values.get(key);
        List<Message> out = new ArrayList<>();
        if (v instanceof List<?> list) {
            for (Object o : list) {
                if (o instanceof Map<?, ?> m) {
                    out.add(fromMap(m));
                }
            }
        }
        return out;
    }

    public Map<String, Object> asMap() {
        return Collections.unmodifiableMap(values);
    }

    @Override
    public Map<String, Object> toJsonMap() {
        return values;
    }

    public String toJson() {
        return Json.stringify(values);
    }

    @Override
    public String toString() {
        return toJson();
    }

    private static LabException missing(String key) {
        return new LabException(ErrorCode.BAD_REQUEST, "Mungon fusha e detyrueshme '" + key + "'");
    }
}
