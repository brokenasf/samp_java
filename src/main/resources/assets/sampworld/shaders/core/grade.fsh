#version 330
#extension GL_ARB_separate_shader_objects : require

#include <sampworld:scene.glsl>

uniform sampler2D ColorSampler;
uniform sampler2D BloomSampler;
uniform sampler2D DepthSampler;
uniform sampler2D ShadowSampler;

#include <sampworld:air.glsl>

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

// Light of the lamps at the hands of the player.
vec3 lamplight(vec3 at) {
    vec3 sum = vec3(0.0);
    for (int i = 0; i < int(Options.x); i++) {
        vec4 lamp = Lamps[i * 3];
        vec4 tone = Lamps[i * 3 + 1];
        vec3 to = lamp.xyz - at;
        float far = length(to);
        float fall = max(1.0 - far / lamp.w, 0.0);
        fall *= fall;
        if (tone.a > 0.5) {
            fall *= smoothstep(0.82, 0.97, dot(-to / max(far, 0.01), Lamps[i * 3 + 2].xyz)) * smoothstep(0.0, 2.5, far);
        }
        sum += tone.rgb * fall;
    }
    return sum * Air.z / (1.0 + 0.9 * max(sum.r, max(sum.g, sum.b)));
}

void main() {
    vec3 color = texelFetch(ColorSampler, ivec2(gl_FragCoord.xy), 0).rgb;
    if (More.x > 0.5 && texelFetch(DepthSampler, ivec2(gl_FragCoord.xy), 0).r > 0.0) {
        vec3 lamps = lamplight(More.yzw);
        color = sunlit(color, More.yzw, Sun.xyz, 1.0, 0.0) + (color * 6.0 + 0.02) * lamps * 0.6;
    }
    if (Options.y > 0.5) {
        color += texture(BloomSampler, texCoord).rgb * mix(0.55, 0.28, SunColour.a);
    }
    color *= mix(vec3(1.0), Grade.rgb, Grade.a);
    float grey = dot(color, vec3(0.299, 0.587, 0.114));
    color = max(mix(vec3(grey), color, 1.1 - 0.15 * SkyBottom.a), 0.0);
    // A soft shoulder above 0.8 and slightly deeper shadows.
    vec3 over = max(color - 0.8, 0.0);
    color = min(color, vec3(0.8)) + over / (1.0 + over * 5.0);
    // Dark hours stay readable.
    color = mix(color, color * color * (3.0 - 2.0 * color), 0.16 * SunColour.a * (1.0 - SkyTop.a));
    fragColor = vec4(color, 1.0);
}
