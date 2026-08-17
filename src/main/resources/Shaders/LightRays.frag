uniform sampler2D m_Texture;
uniform vec2  m_SunScreenPos;   // sun UV position in [0,1]x[0,1]
uniform float m_SunBrightness;  // 0 = night / behind camera, 1 = noon
uniform float m_Intensity;      // master intensity scale

in vec2 texCoord;
out vec4 fragColor;

// Crepuscular-rays parameters
const int   NUM_SAMPLES    = 80;
const float DECAY          = 0.95;  // how fast rays fade from source
const float DENSITY        = 0.90;  // fraction of screen distance covered per pass
const float WEIGHT         = 0.45;  // brightness weight per sample
const float THRESHOLD      = 0.70;  // luminance threshold
const float PROX_SCALE     = 18.0;  // proximity falloff: only bright things near the sun contribute
                                     // exp(-distSq*18) ≈ 0.002 at 0.5 screen-units away → buildings suppressed

void main() {
    vec4 original = texture(m_Texture, texCoord);

    if (m_SunBrightness <= 0.0) {
        fragColor = original;
        return;
    }

    // Walk from the current pixel toward the sun, accumulating bright samples
    vec2 uv    = texCoord;
    vec2 delta = (uv - m_SunScreenPos) * (DENSITY / float(NUM_SAMPLES));

    float decay = 1.0;
    vec3  accum = vec3(0.0);

    for (int i = 0; i < NUM_SAMPLES; i++) {
        uv -= delta;
        vec3  s   = texture(m_Texture, clamp(uv, 0.0, 1.0)).rgb;
        float lum = dot(s, vec3(0.299, 0.587, 0.114));
        // Only pixels brighter than THRESHOLD contribute (sun sphere ~0.88 luma)
        float bright = max(0.0, lum - THRESHOLD) * (1.0 / (1.0 - THRESHOLD));
        // Proximity gate: only bright things NEAR the sun on screen create rays.
        // Suppresses houses/animals which are bright but far from the sun position.
        float dx = uv.x - m_SunScreenPos.x;
        float dy = uv.y - m_SunScreenPos.y;
        float proximity = exp(-(dx*dx + dy*dy) * PROX_SCALE);
        accum += s * bright * decay * WEIGHT * proximity;
        decay *= DECAY;
    }

    // Tint rays warm yellow to match the sun colour
    vec3 sunTint = vec3(1.0, 0.90, 0.55);
    vec3 rays    = accum * sunTint * m_SunBrightness * m_Intensity;

    fragColor = vec4(original.rgb + rays, original.a);
}
