#version 150

uniform float m_SunBrightness;
uniform vec3  m_SunDir;
uniform vec3  g_CameraPosition;
uniform float m_Time;

in vec3 vWorldPos;

out vec4 fragColor;

// Compute an animated wave normal from world-space XZ position and time.
// Uses three overlapping sine-wave layers with different frequencies/directions.
vec3 waveNormal(vec2 pos, float t) {
    // Layer 1: large, slow swell  (NE direction)
    float dx1 =  0.28 * cos(pos.x * 0.22 + t * 0.75);
    float dz1 = -0.24 * cos(pos.y * 0.18 + t * 0.60);
    // Layer 2: medium diagonal chop  (NW direction)
    float dx2 =  0.18 * cos((pos.x - pos.y) * 0.17 + t * 1.10);
    float dz2 =  0.18 * cos((pos.x + pos.y) * 0.14 - t * 0.85);
    // Layer 3: small high-freq ripple  (adds life)
    float dx3 =  0.08 * cos(pos.x * 0.52 - t * 1.90);
    float dz3 = -0.08 * cos(pos.y * 0.46 + t * 1.65);
    return normalize(vec3(-(dx1 + dx2 + dx3), 1.0, -(dz1 + dz2 + dz3)));
}

void main() {
    float t    = m_Time;
    vec2  wpos = vWorldPos.xz;

    // Sample normal at two scales and blend
    vec3 N_large  = waveNormal(wpos * 0.50, t * 0.65);
    vec3 N_small  = waveNormal(wpos * 2.20 + vec2(4.7, 2.1), t * 1.50);
    vec3 N = normalize(N_large * 0.72 + N_small * 0.28);

    vec3 L = normalize(m_SunDir);
    vec3 V = normalize(g_CameraPosition - vWorldPos);

    // Water base colour (deep → shallow tinted by wave slope)
    vec3 deepColor    = vec3(0.05, 0.24, 0.68);
    vec3 shallowColor = vec3(0.16, 0.55, 0.88);
    float crest       = clamp((N.y - 0.86) * 12.0, 0.0, 1.0);
    vec3 waterColor   = mix(deepColor, shallowColor, crest);

    // Diffuse (Lambertian)
    float diff = max(dot(N, L), 0.0);
    vec3 lit   = waterColor * (0.38 + diff * 0.62 * m_SunBrightness);

    // Specular sparkle (Blinn-Phong, tight lobe)
    vec3  H    = normalize(L + V);
    float spec = pow(max(dot(H, N), 0.0), 90.0);

    // High-freq glitter pattern: two crossed sines that shift with time
    float glitter = sin(wpos.x * 6.1 + t * 4.2) * sin(wpos.y * 5.3 - t * 3.7);
    glitter = pow(clamp(glitter * 0.5 + 0.5, 0.0, 1.0), 5.0);  // sharp sparkle bursts

    float sparkleStr = spec * (0.22 + 0.78 * glitter) * m_SunBrightness * 0.65;
    vec3  sparkle    = vec3(1.0, 0.97, 0.88) * sparkleStr;

    vec3 finalColor = lit + sparkle;
    fragColor = vec4(clamp(finalColor, 0.0, 1.5), 0.76);
}
