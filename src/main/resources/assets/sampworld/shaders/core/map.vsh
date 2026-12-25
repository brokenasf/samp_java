#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
layout(location = 3) in vec4 Row0;
layout(location = 4) in vec4 Row1;
layout(location = 5) in vec4 Row2;
// Replaces the vertex colour unless its alpha is negative.
layout(location = 6) in vec4 Tint;

layout(location = 0) out vec2 texCoord0;
layout(location = 1) out vec4 vertexColor;
layout(location = 2) out float viewDistance;

void main() {
    vec4 local = vec4(Position, 1.0);
    vec3 pos = vec3(dot(Row0, local), dot(Row1, local), dot(Row2, local));
    gl_Position = ProjMat * ModelViewMat * vec4(pos, 1.0);
    texCoord0 = UV0;
    vertexColor = Tint.a < 0.0 ? Color : Tint;
    viewDistance = length(pos);
}
