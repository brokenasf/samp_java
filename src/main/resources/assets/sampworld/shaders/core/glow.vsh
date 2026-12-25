#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
// Place of the lamp and the size of its glow.
layout(location = 5) in vec4 Row0;
layout(location = 8) in vec4 Tint;

layout(location = 0) out vec2 offset;
layout(location = 1) out vec4 colour;

void main() {
    // A little towards the eye, so that the lamp itself does not cover its glow.
    vec3 place = Row0.xyz * (1.0 - min(0.5 / max(length(Row0.xyz), 1.0), 0.4));
    vec4 view = ModelViewMat * vec4(place, 1.0);
    view.xy += Position.xy * Row0.w;
    gl_Position = ProjMat * view;
    offset = Position.xy;
    colour = Tint;
}
