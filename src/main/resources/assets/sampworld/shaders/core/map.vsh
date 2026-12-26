#version 330
#extension GL_ARB_separate_shader_objects : require

#include <minecraft:dynamictransforms.glsl>
#include <minecraft:projection.glsl>

layout(location = 0) in vec3 Position;
layout(location = 1) in vec2 UV0;
layout(location = 2) in vec4 Color;
// Zero when the light is baked into the colour; w: 0 for objects, 0.5 for vehicles, 1 for paint and glass.
layout(location = 3) in vec4 Normal;
// What the night colours of the game add to the darkened day; w: cubes to a metre, and 128 in the lattice of the world.
layout(location = 4) in vec4 Night;
layout(location = 5) in vec4 Row0;
layout(location = 6) in vec4 Row1;
layout(location = 7) in vec4 Row2;
// Replaces the vertex colour unless its alpha is negative.
layout(location = 8) in vec4 Tint;

layout(location = 0) out vec2 texCoord0;
layout(location = 1) out vec4 vertexColor;
layout(location = 2) out vec3 ray;
layout(location = 3) out vec4 direction;
layout(location = 4) out vec3 night;
// Place in the lattice of the cubes, metres.
layout(location = 5) out vec3 place;
layout(location = 6) flat out float cubes;

void main() {
    vec4 local = vec4(Position, 1.0);
    ray = vec3(dot(Row0, local), dot(Row1, local), dot(Row2, local));
    gl_Position = ProjMat * ModelViewMat * vec4(ray, 1.0);
    texCoord0 = UV0;
    night = Night.rgb;
    float lattice = floor(Night.a * 255.0 + 0.5);
    place = lattice > 127.5 ? ray + TextureMat[3].yzw : Position;
    cubes = mod(lattice, 128.0);
    vertexColor = Tint.a < 0.0 ? Color : Tint;
    direction = vec4(dot(Row0.xyz, Normal.xyz), dot(Row1.xyz, Normal.xyz), dot(Row2.xyz, Normal.xyz), Normal.w);
}
