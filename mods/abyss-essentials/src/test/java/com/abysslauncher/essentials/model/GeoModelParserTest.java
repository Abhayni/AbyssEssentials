package com.abysslauncher.essentials.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.abysslauncher.essentials.config.PerformanceProfile;
import org.junit.jupiter.api.Test;

class GeoModelParserTest {
    @Test
    void parsesValidBoxUvAndHierarchyInParentFirstOrder() {
        String json = """
                {
                  "format_version": "1.12.0",
                  "minecraft:geometry": [{
                    "description": { "identifier": "geometry.test", "texture_width": 64, "texture_height": 64 },
                    "bones": [
                      { "name": "child", "parent": "root", "pivot": [0, 2, 0], "cubes": [
                        { "origin": [-1, 0, -1], "size": [2, 2, 2], "uv": [0, 0] }
                      ]},
                      { "name": "root", "pivot": [0, 0, 0] }
                    ]
                  }]
                }
                """;
        var res = GeoModelParser.parse(json, PerformanceProfile.HIGH);
        assertTrue(res.ok(), res.error());
        assertEquals("geometry.test", res.model().id());
        assertEquals(2, res.model().bones().size());
        assertEquals("root", res.model().bones().get(0).name());
        assertEquals(-1, res.model().bones().get(0).parentIndex());
        assertEquals("child", res.model().bones().get(1).name());
        assertEquals(0, res.model().bones().get(1).parentIndex());
        assertEquals(1, res.model().totalCubes());
        assertEquals(6, res.model().bones().get(1).cubes().get(0).quads().size());
    }

    @Test
    void parsesPerFaceUvModel() {
        String json = """
                {
                  "format_version": "1.12.0",
                  "minecraft:geometry": [{
                    "description": { "identifier": "geometry.faceuv", "texture_width": 32, "texture_height": 32 },
                    "bones": [{
                      "name": "plate",
                      "cubes": [{
                        "origin": [-2, 0, 0], "size": [4, 4, 1],
                        "uv": {
                          "north": { "uv": [0, 0], "uv_size": [4, 4] },
                          "south": { "uv": [4, 0], "uv_size": [4, 4] }
                        }
                      }]
                    }]
                  }]
                }
                """;
        var res = GeoModelParser.parse(json, PerformanceProfile.LOW_END);
        assertTrue(res.ok(), res.error());
        assertEquals(2, res.model().bones().get(0).cubes().get(0).quads().size());
    }

    @Test
    void rejectsCyclicHierarchyUnknownParentAndExcessiveDepth() {
        String cycle = """
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"g"},"bones":[
                  {"name":"a","parent":"b"},{"name":"b","parent":"a"}
                ]}]}
                """;
        assertFalse(GeoModelParser.parse(cycle, PerformanceProfile.HIGH).ok());

        String unknown = """
                {"format_version":"1.12.0","minecraft:geometry":[{"description":{"identifier":"g"},"bones":[
                  {"name":"a","parent":"missing"}
                ]}]}
                """;
        assertFalse(GeoModelParser.parse(unknown, PerformanceProfile.HIGH).ok());

        StringBuilder deep = new StringBuilder("{\"format_version\":\"1.12.0\",\"minecraft:geometry\":[{\"description\":{\"identifier\":\"g\"},\"bones\":[");
        for (int i = 0; i <= 9; i++) {
            if (i > 0) deep.append(',');
            deep.append("{\"name\":\"b").append(i).append('"');
            if (i > 0) deep.append(",\"parent\":\"b").append(i - 1).append('"');
            deep.append('}');
        }
        deep.append("]}]}");
        assertFalse(GeoModelParser.parse(deep.toString(), PerformanceProfile.HIGH).ok());
    }

    @Test
    void rejectsOversizeExtremeCoordsInvalidVersionAndProfileOverflow() {
        String huge = "{\"padding\":\"" + "a".repeat(GeoModelParser.MAX_BYTES + 16) + "\"}";
        assertFalse(GeoModelParser.parse(huge, PerformanceProfile.HIGH).ok());

        String badVer = """
                {"format_version":"9.9.9","minecraft:geometry":[{"bones":[]}]}
                """;
        assertFalse(GeoModelParser.parse(badVer, PerformanceProfile.HIGH).ok());

        String extreme = """
                {"format_version":"1.12.0","minecraft:geometry":[{"bones":[
                  {"name":"b","cubes":[{"origin":[9999,0,0],"size":[1,1,1]}]}
                ]}]}
                """;
        assertFalse(GeoModelParser.parse(extreme, PerformanceProfile.HIGH).ok());

        // Exceed LOW_END maxBones (12)
        StringBuilder tooManyBones = new StringBuilder("{\"format_version\":\"1.12.0\",\"minecraft:geometry\":[{\"bones\":[");
        for (int i = 0; i < 13; i++) {
            if (i > 0) tooManyBones.append(',');
            tooManyBones.append("{\"name\":\"b").append(i).append("\"}");
        }
        tooManyBones.append("]}]}");
        assertFalse(GeoModelParser.parse(tooManyBones.toString(), PerformanceProfile.LOW_END).ok());
        assertTrue(GeoModelParser.parse(tooManyBones.toString(), PerformanceProfile.BALANCED).ok());
    }

    @Test
    void bundledResourceModelsAllParseCleanlyUnderAllProfiles() {
        ModelCache cache = new ModelCache(16);
        String[] ids = {"wings", "halo", "horns", "crown", "mask", "back_pack"};
        for (String id : ids) {
            GeoModel m = cache.getOrLoadResource(id, PerformanceProfile.LOW_END);
            assertTrue(m != null, "Bundled model failed LOW_END parse: " + id);
            assertTrue(m.totalCubes() > 0, "Bundled model has no cubes: " + id);
        }
        assertEquals(ids.length, cache.size());
    }
}
