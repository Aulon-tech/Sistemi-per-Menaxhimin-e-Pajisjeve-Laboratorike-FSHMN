package fshmn.lab.common;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Serializues/parsues minimal JSON (RFC 8259) pa varësi të jashtme.
 * Përdoret si format i mesazheve në protokollin klient–server.
 *
 * Parsimi kthen: Map (objekt), List (varg), String, Long/Double (numër), Boolean, null.
 */
public final class Json {
    private static final int MAX_DEPTH = 64;

    private Json() {
    }

    // ------------------------------------------------------------------ shkrimi

    public static String stringify(Object value) {
        StringBuilder sb = new StringBuilder(128);
        write(sb, value);
        return sb.toString();
    }

    private static void write(StringBuilder sb, Object v) {
        if (v == null) {
            sb.append("null");
        } else if (v instanceof String s) {
            quote(sb, s);
        } else if (v instanceof Boolean b) {
            sb.append(b.booleanValue());
        } else if (v instanceof Double || v instanceof Float) {
            double d = ((Number) v).doubleValue();
            sb.append(Double.isFinite(d) ? Double.toString(d) : "null");
        } else if (v instanceof BigDecimal bd) {
            sb.append(bd.toPlainString());
        } else if (v instanceof Number n) {
            sb.append(n);
        } else if (v instanceof JsonWritable w) {
            write(sb, w.toJsonMap());
        } else if (v instanceof Map<?, ?> m) {
            sb.append('{');
            boolean first = true;
            for (Map.Entry<?, ?> e : m.entrySet()) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                quote(sb, String.valueOf(e.getKey()));
                sb.append(':');
                write(sb, e.getValue());
            }
            sb.append('}');
        } else if (v instanceof Iterable<?> it) {
            sb.append('[');
            boolean first = true;
            for (Object o : it) {
                if (!first) {
                    sb.append(',');
                }
                first = false;
                write(sb, o);
            }
            sb.append(']');
        } else if (v instanceof Object[] arr) {
            write(sb, Arrays.asList(arr));
        } else if (v instanceof LocalDateTime t) {
            quote(sb, Protocol.format(t));
        } else if (v instanceof Enum<?> e) {
            quote(sb, e.name());
        } else {
            quote(sb, v.toString());
        }
    }

    private static void quote(StringBuilder sb, String s) {
        sb.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    // ------------------------------------------------------------------ leximi

    public static Object parse(String text) {
        if (text == null) {
            throw new LabException(ErrorCode.BAD_REQUEST, "JSON bosh");
        }
        Parser p = new Parser(text);
        p.skipWs();
        Object value = p.readValue();
        p.skipWs();
        if (p.pos != text.length()) {
            throw p.error("karaktere të tepërta pas vlerës");
        }
        return value;
    }

    private static final class Parser {
        private final String s;
        private int pos;
        private int depth;

        Parser(String s) {
            this.s = s;
        }

        Object readValue() {
            skipWs();
            char c = peek();
            switch (c) {
                case '{':
                    return readObject();
                case '[':
                    return readArray();
                case '"':
                    return readString();
                case 't':
                    expect("true");
                    return Boolean.TRUE;
                case 'f':
                    expect("false");
                    return Boolean.FALSE;
                case 'n':
                    expect("null");
                    return null;
                default:
                    if (c == '-' || (c >= '0' && c <= '9')) {
                        return readNumber();
                    }
                    throw error("karakter i papritur '" + c + "'");
            }
        }

        private Map<String, Object> readObject() {
            enter();
            pos++; // '{'
            Map<String, Object> map = new LinkedHashMap<>();
            skipWs();
            if (peek() == '}') {
                pos++;
                depth--;
                return map;
            }
            while (true) {
                skipWs();
                if (peek() != '"') {
                    throw error("pritej çelës në thonjëza");
                }
                String key = readString();
                skipWs();
                if (peek() != ':') {
                    throw error("pritej ':'");
                }
                pos++;
                map.put(key, readValue());
                skipWs();
                char c = peek();
                pos++;
                if (c == ',') {
                    continue;
                }
                if (c == '}') {
                    break;
                }
                throw error("pritej ',' ose '}'");
            }
            depth--;
            return map;
        }

        private List<Object> readArray() {
            enter();
            pos++; // '['
            List<Object> list = new ArrayList<>();
            skipWs();
            if (peek() == ']') {
                pos++;
                depth--;
                return list;
            }
            while (true) {
                list.add(readValue());
                skipWs();
                char c = peek();
                pos++;
                if (c == ',') {
                    continue;
                }
                if (c == ']') {
                    break;
                }
                throw error("pritej ',' ose ']'");
            }
            depth--;
            return list;
        }

        private String readString() {
            pos++; // '"'
            StringBuilder sb = new StringBuilder();
            while (true) {
                if (pos >= s.length()) {
                    throw error("string i pambyllur");
                }
                char c = s.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\') {
                    if (pos >= s.length()) {
                        throw error("escape i papërfunduar");
                    }
                    char e = s.charAt(pos++);
                    switch (e) {
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case '/' -> sb.append('/');
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 > s.length()) {
                                throw error("escape \\u i papërfunduar");
                            }
                            try {
                                sb.append((char) Integer.parseInt(s.substring(pos, pos + 4), 16));
                            } catch (NumberFormatException ex) {
                                throw error("escape \\u i pavlefshëm");
                            }
                            pos += 4;
                        }
                        default -> throw error("escape i pavlefshëm '\\" + e + "'");
                    }
                } else if (c < 0x20) {
                    throw error("karakter kontrolli brenda stringut");
                } else {
                    sb.append(c);
                }
            }
        }

        private Object readNumber() {
            int start = pos;
            while (pos < s.length() && "0123456789+-.eE".indexOf(s.charAt(pos)) >= 0) {
                pos++;
            }
            String num = s.substring(start, pos);
            try {
                if (num.indexOf('.') >= 0 || num.indexOf('e') >= 0 || num.indexOf('E') >= 0) {
                    return Double.parseDouble(num);
                }
                return Long.parseLong(num);
            } catch (NumberFormatException ex) {
                throw error("numër i pavlefshëm '" + num + "'");
            }
        }

        private void enter() {
            if (++depth > MAX_DEPTH) {
                throw error("strukturë shumë e thellë");
            }
        }

        private char peek() {
            if (pos >= s.length()) {
                throw error("fund i papritur i tekstit");
            }
            return s.charAt(pos);
        }

        private void expect(String word) {
            if (!s.startsWith(word, pos)) {
                throw error("pritej '" + word + "'");
            }
            pos += word.length();
        }

        void skipWs() {
            while (pos < s.length()) {
                char c = s.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }

        LabException error(String msg) {
            return new LabException(ErrorCode.BAD_REQUEST, "JSON i pavlefshëm (pozicioni " + pos + "): " + msg);
        }
    }
}
