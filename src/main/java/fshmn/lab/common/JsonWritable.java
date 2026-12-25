package fshmn.lab.common;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Objekt që di të paraqitet si objekt JSON (për transmetim në rrjet).
 */
public interface JsonWritable {

    Map<String, Object> toJsonMap();

    /** Ndërton një Map me renditje të ruajtur; ndryshe nga Map.of lejon vlera null. */
    static Map<String, Object> fields(Object... keyValues) {
        if (keyValues.length % 2 != 0) {
            throw new IllegalArgumentException("Numër tek argumentesh (çelës/vlerë)");
        }
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }
}
