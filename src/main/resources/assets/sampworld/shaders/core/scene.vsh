#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:fullscreen_triangle.glsl>
#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) out vec2 texCoord;
// The place of a pixel is start + depth * step, divided by w.
layout(location = 1) out vec4 start;
layout(location = 2) flat out vec4 stride;

void main() {
    vec2 position = fullscreen_triangle_position();
    #ifdef RENDERPEARL_DEPTH_IS_ZERO_TO_ONE
    float z = 0.0;
    float span = 1.0;
    #else
    float z = -1.0;
    float span = 2.0;
    #endif
    gl_Position = vec4(position, z, 1.0);
    texCoord = position * 0.5 + 0.5;
    mat4 back = inverse(ProjMat * ModelViewMat);
    start = back * vec4(position, z, 1.0);
    stride = back[2] * span;
}
