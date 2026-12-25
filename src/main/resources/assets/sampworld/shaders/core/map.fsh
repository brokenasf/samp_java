#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fog.glsl>
#include <minecraft:dynamictransforms.glsl>

uniform sampler2D Sampler0;

layout(location = 0) in vec2 texCoord0;
layout(location = 1) in vec4 vertexColor;
layout(location = 2) in float viewDistance;

layout(location = 0) out vec4 fragColor;

// ColorModulator: brightness, fog start, fog end, alpha below which a pixel is dropped.
void main() {
    vec4 color = texture(Sampler0, texCoord0) * vertexColor;
    if (color.a < ColorModulator.a) {
        discard;
    }
    float fog = clamp((viewDistance - ColorModulator.g) / (ColorModulator.b - ColorModulator.g), 0.0, 1.0);
    fragColor = vec4(mix(color.rgb * ColorModulator.r, FogColor.rgb, fog), color.a);
}
