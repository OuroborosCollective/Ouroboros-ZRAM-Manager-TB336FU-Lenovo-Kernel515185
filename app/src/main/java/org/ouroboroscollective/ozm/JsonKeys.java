package org.ouroboroscollective.ozm;

import org.json.JSONObject;

import java.util.HashSet;
import java.util.Iterator;
import java.util.Set;

/** Android org.json exposes keys() but not the JVM-only keySet() convenience method. */
final class JsonKeys {
    private JsonKeys() {}

    static Set<String> of(JSONObject object) {
        if (object == null) throw new IllegalArgumentException("JSON object required");
        Set<String> keys = new HashSet<>();
        Iterator<String> iterator = object.keys();
        while (iterator.hasNext()) keys.add(iterator.next());
        return keys;
    }
}
