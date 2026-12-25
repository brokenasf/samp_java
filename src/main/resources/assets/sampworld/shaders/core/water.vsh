#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 5) in vec4 Row0;
layout(location = 6) in vec4 Row1;
layout(location = 7) in vec4 Row2;

layout(location = 0) out vec2 place;
layout(location = 1) out vec3 ray;

void main() {
    vec4 local = vec4(Position, 1.0);
    ray = vec3(dot(Row0, local), dot(Row1, local), dot(Row2, local));
    gl_Position = ProjMat * ModelViewMat * vec4(ray, 1.0);
    place = Position.xy;
}
