#version 330
#extension GL_ARB_separate_shader_objects : require

#include <sampworld:scene.glsl>

uniform sampler2D ColorSampler;
uniform sampler2D BloomSampler;

layout(location = 0) in vec2 texCoord;

layout(location = 0) out vec4 fragColor;

void main() {
    vec3 color = texelFetch(ColorSampler, ivec2(gl_FragCoord.xy), 0).rgb;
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
