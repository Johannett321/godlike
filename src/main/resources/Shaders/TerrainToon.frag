uniform float m_SunBrightness;
uniform vec3 m_SunDir;
uniform sampler2D m_RiverMask;

in float vHeight;
in vec3  vNormal;
in vec2  vRiverUV;

out vec4 fragColor;

// 5-level toon shading for more depth
float toonShade(float d) {
    if (d > 0.85) return 1.15;
    if (d > 0.65) return 0.95;
    if (d > 0.45) return 0.72;
    if (d > 0.25) return 0.52;
    return 0.35;
}

float terrace(float h, float step) {
    return floor(h / step) * step;
}

// Dark contour line at the bottom edge of each terrace band — the Godus strata look
float contourShade(float h, float step) {
    float within = mod(h, step) / step; // 0..1 position within current band
    if (within < 0.10) return 0.45;     // dark edge
    if (within < 0.18) return 0.75;     // soft shoulder
    return 1.0;
}

vec3 elevationColor(float h) {
    float th = terrace(h, 0.07);

    if (th < 0.10) return vec3(0.05, 0.22, 0.72);  // deep water
    if (th < 0.18) return vec3(0.14, 0.52, 0.95);  // shallow water
    if (th < 0.24) return vec3(1.00, 0.90, 0.45);  // sand
    if (th < 0.52) return vec3(0.22, 0.82, 0.16);  // grass
    if (th < 0.66) return vec3(0.16, 0.58, 0.12);  // highland
    if (th < 0.82) return vec3(0.60, 0.62, 0.64);  // rock
    return vec3(0.98, 0.99, 1.00);                  // snow
}

void main() {
    vec3  lightDir = normalize(m_SunDir);
    vec3  base     = elevationColor(vHeight);

    // Blend in river colour where the mask says so
    float riverMask = texture(m_RiverMask, vRiverUV).r;
    base = mix(base, vec3(0.14, 0.52, 0.90), riverMask * 0.75);

    float diff    = max(dot(normalize(vNormal), lightDir), 0.0);
    float shade   = toonShade(diff);
    float contour = contourShade(vHeight, 0.07);

    vec3 lit = base * (contour * shade);

    // Saturation boost — push colours away from grey
    float lum = dot(lit, vec3(0.299, 0.587, 0.114));
    lit = mix(vec3(lum), lit, 1.35);

    fragColor = vec4(clamp(lit, 0.0, 1.0), 1.0);
}
