#ifndef SAMPWORLD_SCENE_GLSL
#define SAMPWORLD_SCENE_GLSL

// Written by Atmosphere.java. Positions are relative to the eye, in axes of Minecraft.
layout(std140) uniform Scene {
    // To the near and the far half of the shadow map: 0..1 inside.
    mat4 ShadowNear;
    mat4 ShadowFar;
    // The same for the map of roofs, seen from above.
    mat4 Roof;
    // Direction to the sun or the moon; strength of its shadows.
    vec4 Sun;
    // Where the sun stands in the sky; how clear the round sun is seen, 0 when Minecraft draws its own.
    vec4 Disc;
    // Colour of the sun light; 1 by day, 0 at night.
    vec4 SunColour;
    // Upper sky; rain.
    vec4 SkyTop;
    // Lower sky; clouds.
    vec4 SkyBottom;
    // Colour filter of the hour; its share.
    vec4 Grade;
    // Eye in the world, wrapped for the noise; y holds seconds, w the height over the sea.
    vec4 Eye;
    // Haze, lightning, lamps, sandstorm.
    vec4 Air;
    // Number of lamps, 1 for high quality, size of a shadow texel, 1 indoors.
    vec4 Options;
    // 1 when the hands of the player are in sight; where they are.
    vec4 More;
    // Three for a lamp: position and reach; colour and 1 for a beam; direction of the beam.
    vec4 Lamps[96];
};

#endif
