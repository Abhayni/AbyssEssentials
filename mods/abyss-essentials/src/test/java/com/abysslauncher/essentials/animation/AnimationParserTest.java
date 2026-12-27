package com.abysslauncher.essentials.animation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AnimationParserTest {
    @Test
    void parsesSafeNumericBedrockAnimation() {
        String json = """
                {
                  "format_version": "1.8.0",
                  "animations": {
                    "animation.abyss.wave": {
                      "loop": true,
                      "animation_length": 1.0,
                      "bones": {
                        "wing_left": {
                          "rotation": {
                            "0.0": [0, 0, 0],
                            "0.5": { "post": [0, 25, 0], "lerp_mode": "ease_in_out_sine" },
                            "1.0": [0, 0, 0]
                          }
                        }
                      }
                    }
                  }
                }
                """;
        var res = AnimationParser.parse(json);
        assertTrue(res.ok(), res.error());
        var clip = res.clips().get("animation.abyss.wave");
        assertEquals(AnimationClip.LoopMode.LOOP, clip.loopMode());
        assertEquals(1.0f, clip.lengthSec(), 1e-3f);
        float[] out = new float[3];
        clip.tracks().get("wing_left").rotation().sample(0.5f, out);
        assertEquals(25f, out[1], 1e-3f);
    }

    @Test
    void rejectsMolangStringsOversizeExtremeValuesAndBadDepth() {
        String molang = """
                {"animations":{"bad":{"bones":{"arm":{"rotation":["math.sin(query.anim_time * 90)", 0, 0]}}}}}
                """;
        assertFalse(AnimationParser.parse(molang).ok());

        String molangKf = """
                {"animations":{"bad":{"bones":{"arm":{"rotation":{"0.0":"math.cos(q.life_time)"}}}}}}
                """;
        assertFalse(AnimationParser.parse(molangKf).ok());

        String extremeRot = """
                {"animations":{"bad":{"bones":{"arm":{"rotation":[9999, 0, 0]}}}}}
                """;
        assertFalse(AnimationParser.parse(extremeRot).ok());

        String badScale = """
                {"animations":{"bad":{"bones":{"arm":{"scale":[50, 1, 1]}}}}}
                """;
        assertFalse(AnimationParser.parse(badScale).ok());

        String huge = "{\"pad\":\"" + "x".repeat(AnimationParser.MAX_BYTES + 10) + "\"}";
        assertFalse(AnimationParser.parse(huge).ok());
    }
}
