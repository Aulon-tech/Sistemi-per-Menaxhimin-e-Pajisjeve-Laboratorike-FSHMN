package fshmn.lab.model;

import fshmn.lab.common.JsonWritable;

import java.util.Map;

/** Njësi laboratorike e FSHMN-së. */
public record Laboratory(long id, String name, String building, String room, String description, int typeCount)
        implements JsonWritable {

    @Override
    public Map<String, Object> toJsonMap() {
        return JsonWritable.fields("id", id, "name", name, "building", building, "room", room,
                "description", description, "typeCount", typeCount);
    }
}
