package com.godlike.systems;

import com.jme3.asset.AssetManager;
import com.jme3.light.AmbientLight;
import com.jme3.light.DirectionalLight;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.ColorRGBA;
import com.jme3.math.FastMath;
import com.jme3.math.Vector3f;
import com.jme3.renderer.ViewPort;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Box;
import com.jme3.scene.shape.Sphere;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Manages the day/night cycle, sun, moon, clouds, weather, rain, and thunder.
 *
 * Day cycle: ~6 real minutes per full day.
 *
 * Weather states (lightest to heaviest):
 *   ALMOST_CLEAR  – a few wispy clouds, bright sky
 *   FEW_CLOUDS    – scattered clouds
 *   MANY_CLOUDS   – broken cloud cover
 *   LOTS_OF_CLOUDS– heavy but not solid cover
 *   OVERCAST      – solid grey blanket
 *   RAINY         – overcast + rain
 *   THUNDERSTORM  – overcast + rain + lightning flashes + thunder
 */
public class SkySystem {

    // ── Time ──────────────────────────────────────────────────────────────────
    private static final float DAY_DURATION = 360f;
    private static final float TWO_PI = FastMath.TWO_PI;

    private float dayTime = 0.25f; // 0=midnight, 0.25=dawn, 0.5=noon, 0.75=dusk

    // ── Weather ───────────────────────────────────────────────────────────────
    private enum WeatherState {
        ALMOST_CLEAR, FEW_CLOUDS, MANY_CLOUDS, LOTS_OF_CLOUDS, OVERCAST, RAINY, THUNDERSTORM
    }
    private WeatherState weather = WeatherState.FEW_CLOUDS;
    private float weatherTimer     = 0f;
    private float nextWeatherChange = 90f;
    private final Random rng = new Random(54321L);

    // ── Thunder / lightning ───────────────────────────────────────────────────
    private float lightningFlash   = 0f;   // 0=none, 1=peak; decays exponentially
    private float thunderTimer     = 0f;   // countdown to next strike
    private float thunderSoundDelay = 0f;  // seconds until boom plays after flash
    private boolean thunderBoomPending = false;
    private Runnable onThunder;            // wired by Main → SoundManager

    // ── Orbit ─────────────────────────────────────────────────────────────────
    private static final float ORBIT_RADIUS = 280f;

    // ── Scene refs ────────────────────────────────────────────────────────────
    private final AssetManager assetManager;
    private final Node rootNode;
    private final ViewPort viewPort;
    private final AmbientLight ambientLight;
    private final DirectionalLight sunLight;

    private float sunBrightness = 1f;

    // ── Geometry ──────────────────────────────────────────────────────────────
    private Geometry sunGeo;
    private Geometry moonGeo;
    private final Node cloudNode = new Node("clouds");
    private final Node rainNode  = new Node("rain");

    private static final int CLOUD_COUNT = 14;
    private static final int RAIN_COUNT  = 350;

    private final float[] cloudX     = new float[CLOUD_COUNT];
    private final float[] cloudZ     = new float[CLOUD_COUNT];
    private final float[] cloudSpeed = new float[CLOUD_COUNT];

    // Per-cloud opacity (each cloud fades in/out independently)
    private final float[] cloudCurrentOpacity = new float[CLOUD_COUNT];
    private final float[] cloudTargetOpacity  = new float[CLOUD_COUNT];

    private final float[] rainX = new float[RAIN_COUNT];
    private final float[] rainY = new float[RAIN_COUNT];
    private final float[] rainZ = new float[RAIN_COUNT];

    // ── Stars ─────────────────────────────────────────────────────────────────
    private static final int   STAR_COUNT  = 150;
    private static final float STAR_RADIUS = 260f;

    private final Node          starField    = new Node("starField");
    private final List<Material> starMats    = new ArrayList<>(STAR_COUNT);
    private final float[]        starPhase   = new float[STAR_COUNT];  // per-star twinkle phase
    private final float[]        starSpeed   = new float[STAR_COUNT];  // twinkle speed (rad/s)
    private float                starTime    = 0f;

    public SkySystem(AssetManager assetManager, Node rootNode, ViewPort viewPort,
                     AmbientLight ambientLight, DirectionalLight sunLight) {
        this.assetManager = assetManager;
        this.rootNode     = rootNode;
        this.viewPort     = viewPort;
        this.ambientLight = ambientLight;
        this.sunLight     = sunLight;

        buildSun();
        buildMoon();
        buildClouds();
        buildRain();
        buildStars();

        // Apply starting weather (FEW_CLOUDS) so clouds are visible from frame 1
        applyWeatherToCloudTargets();
        // Seed current opacities to target so there's no fade-in at startup
        System.arraycopy(cloudTargetOpacity, 0, cloudCurrentOpacity, 0, CLOUD_COUNT);
    }

    // ── Public API ─────────────────────────────────────────────────────────────

    public void setOnThunder(Runnable cb) { this.onThunder = cb; }

    // ── Main update ───────────────────────────────────────────────────────────

    public void update(float tpf) {
        dayTime = (dayTime + tpf / DAY_DURATION) % 1f;
        float angle = dayTime * TWO_PI;

        updateSunMoon(angle);
        updateSkyColor();
        updateWeather(tpf);
        updateThunder(tpf);
        updateClouds(tpf);
        updateRain(tpf);
        updateStars(tpf);
    }

    // ── Sun & Moon ────────────────────────────────────────────────────────────

    private void updateSunMoon(float angle) {
        float sunAngle = angle - FastMath.HALF_PI;
        float sx = FastMath.cos(sunAngle) * ORBIT_RADIUS;
        float sy = FastMath.sin(sunAngle) * ORBIT_RADIUS;
        float sz = ORBIT_RADIUS * 0.15f;

        sunGeo.setLocalTranslation(sx, sy, sz);
        sunGeo.setCullHint(sy > -20f ? com.jme3.scene.Spatial.CullHint.Dynamic
                                     : com.jme3.scene.Spatial.CullHint.Always);
        moonGeo.setLocalTranslation(-sx, -sy, -sz);
        moonGeo.setCullHint(sy < 20f ? com.jme3.scene.Spatial.CullHint.Dynamic
                                     : com.jme3.scene.Spatial.CullHint.Always);
        if (sy > 0) {
            sunLight.setDirection(new Vector3f(-sx, -sy, -sz).normalizeLocal());
        }
    }

    // ── Sky colour ────────────────────────────────────────────────────────────

    private void updateSkyColor() {
        float n = dayTime;
        ColorRGBA sky;
        float brightness;

        if (n < 0.20f) {
            float t = n / 0.20f;
            sky = lerp(NIGHT_SKY, DAWN_SKY, t);
            brightness = lerp(0.05f, 0.30f, t);
        } else if (n < 0.30f) {
            float t = (n - 0.20f) / 0.10f;
            sky = lerp(DAWN_SKY, DAY_SKY, t);
            brightness = lerp(0.30f, 1.0f, t);
        } else if (n < 0.70f) {
            sky = DAY_SKY;
            brightness = 1.0f;
        } else if (n < 0.75f) {
            float t = (n - 0.70f) / 0.05f;
            sky = lerp(DAY_SKY, SUNSET_SKY, t);
            brightness = lerp(1.0f, 0.6f, t);
        } else if (n < 0.80f) {
            float t = (n - 0.75f) / 0.05f;
            sky = lerp(SUNSET_SKY, DUSK_SKY, t);
            brightness = lerp(0.6f, 0.15f, t);
        } else {
            float t = (n - 0.80f) / 0.20f;
            sky = lerp(DUSK_SKY, NIGHT_SKY, t);
            brightness = lerp(0.15f, 0.05f, t);
        }

        // Darken based on cloud cover
        float weatherDarken = switch (weather) {
            case ALMOST_CLEAR   -> 0.00f;
            case FEW_CLOUDS     -> 0.06f;
            case MANY_CLOUDS    -> 0.14f;
            case LOTS_OF_CLOUDS -> 0.22f;
            case OVERCAST       -> 0.32f;
            case RAINY          -> 0.44f;
            case THUNDERSTORM   -> 0.52f;
        };
        sky = lerp(sky, OVERCAST_SKY, weatherDarken);

        // Lightning flash: briefly bleach sky toward white
        if (lightningFlash > 0.01f) {
            sky = lerp(sky, LIGHTNING_SKY, lightningFlash * 0.7f);
        }

        this.sunBrightness = brightness;
        viewPort.setBackgroundColor(sky);

        float ambient = FastMath.clamp(brightness * 0.45f, 0.04f, 0.45f);
        // Lightning spikes ambient to bright white
        float flashBoost = lightningFlash * 1.8f;
        ambientLight.setColor(new ColorRGBA(
            Math.min(1f, ambient + flashBoost),
            Math.min(1f, ambient * 0.95f + flashBoost),
            Math.min(1f, ambient * 0.85f + flashBoost),
            1f));

        float sunI = FastMath.clamp(brightness * (1f - weatherDarken * 0.7f), 0f, 1f);
        sunLight.setColor(new ColorRGBA(sunI, sunI * 0.92f, sunI * 0.80f, 1f));
    }

    // ── Weather transitions ───────────────────────────────────────────────────

    private void updateWeather(float tpf) {
        weatherTimer += tpf;
        if (weatherTimer < nextWeatherChange) return;
        weatherTimer = 0f;
        nextWeatherChange = 90f + rng.nextFloat() * 150f; // 1.5–4 min

        // Weighted roll: bias toward lighter weather, thunderstorm rare
        int roll = rng.nextInt(100);
        weather = switch (roll) {
            case  0, 1, 2, 3,  4,  5,  6,  7,  8,  9,
                 10,11,12,13, 14, 15, 16, 17, 18, 19,
                 20,21,22,23, 24                        -> WeatherState.ALMOST_CLEAR;   // 25 %
            case 25,26,27,28, 29, 30, 31, 32, 33, 34,
                 35,36,37,38, 39, 40, 41, 42, 43, 44,
                 45,46,47,48, 49                        -> WeatherState.FEW_CLOUDS;     // 25 %
            case 50,51,52,53, 54, 55, 56, 57, 58, 59,
                 60,61,62,63, 64, 65, 66, 67, 68, 69   -> WeatherState.MANY_CLOUDS;    // 20 %
            case 70,71,72,73, 74, 75, 76, 77, 78, 79,
                 80,81,82,83, 84                        -> WeatherState.LOTS_OF_CLOUDS; // 15 %
            case 85,86,87,88, 89, 90, 91, 92           -> WeatherState.OVERCAST;        //  8 %
            case 93,94,95,96, 97                        -> WeatherState.RAINY;          //  5 %
            default                                     -> WeatherState.THUNDERSTORM;   //  2 %
        };

        applyWeatherToCloudTargets();

        boolean raining = weather == WeatherState.RAINY || weather == WeatherState.THUNDERSTORM;
        rainNode.setCullHint(raining ? com.jme3.scene.Spatial.CullHint.Dynamic
                                     : com.jme3.scene.Spatial.CullHint.Always);

        // Reset thunder countdown when entering thunderstorm
        if (weather == WeatherState.THUNDERSTORM) {
            thunderTimer = 5f + rng.nextFloat() * 8f; // first strike in 5–13 s
        }
    }

    /**
     * Sets per-cloud opacity targets based on the current weather state.
     * Heavier weather = more clouds at higher opacity.
     */
    private void applyWeatherToCloudTargets() {
        int   activeCount   = switch (weather) {
            case ALMOST_CLEAR   ->  3;
            case FEW_CLOUDS     ->  5;
            case MANY_CLOUDS    ->  8;
            case LOTS_OF_CLOUDS -> 11;
            case OVERCAST, RAINY, THUNDERSTORM -> CLOUD_COUNT;
        };
        float baseOpacity = switch (weather) {
            case ALMOST_CLEAR   -> 0.22f;
            case FEW_CLOUDS     -> 0.48f;
            case MANY_CLOUDS    -> 0.68f;
            case LOTS_OF_CLOUDS -> 0.80f;
            case OVERCAST       -> 0.90f;
            case RAINY          -> 0.94f;
            case THUNDERSTORM   -> 0.98f;
        };
        for (int i = 0; i < CLOUD_COUNT; i++) {
            cloudTargetOpacity[i] = (i < activeCount) ? baseOpacity : 0f;
        }
    }

    // ── Thunder / lightning ───────────────────────────────────────────────────

    private void updateThunder(float tpf) {
        // Decay any active flash
        if (lightningFlash > 0f) {
            lightningFlash *= (float) Math.pow(0.04f, tpf); // very fast decay
            if (lightningFlash < 0.005f) lightningFlash = 0f;
        }

        // Pending sound delay
        if (thunderBoomPending) {
            thunderSoundDelay -= tpf;
            if (thunderSoundDelay <= 0f) {
                thunderBoomPending = false;
                if (onThunder != null) onThunder.run();
            }
        }

        if (weather != WeatherState.THUNDERSTORM) return;

        thunderTimer -= tpf;
        if (thunderTimer > 0f) return;

        // Fire a lightning strike
        lightningFlash = 1.0f;

        // Thunder follows 0.3–2.5 s after the flash (distance illusion)
        thunderSoundDelay = 0.3f + rng.nextFloat() * 2.2f;
        thunderBoomPending = true;

        // Schedule next strike in 8–25 s
        thunderTimer = 8f + rng.nextFloat() * 17f;
    }

    // ── Clouds ────────────────────────────────────────────────────────────────

    private void updateClouds(float tpf) {
        float lerpRate = tpf * 0.25f; // slow opacity transitions

        for (int i = 0; i < CLOUD_COUNT; i++) {
            cloudX[i] += cloudSpeed[i] * tpf;
            if (cloudX[i] > 180f) cloudX[i] = -180f;

            // Lerp each cloud's opacity toward its individual target
            cloudCurrentOpacity[i] += (cloudTargetOpacity[i] - cloudCurrentOpacity[i]) * lerpRate;

            com.jme3.scene.Spatial cloud = cloudNode.getChild(i);
            if (cloud instanceof Node cn) {
                cn.setLocalTranslation(cloudX[i], cn.getLocalTranslation().y, cloudZ[i]);
                float alpha = cloudCurrentOpacity[i];
                for (int j = 0; j < cn.getQuantity(); j++) {
                    if (cn.getChild(j) instanceof Geometry geo) {
                        geo.getMaterial().setColor("Color",
                                new ColorRGBA(0.96f, 0.97f, 1.00f, alpha));
                    }
                }
            }
        }
    }

    // ── Rain ──────────────────────────────────────────────────────────────────

    private void updateRain(float tpf) {
        boolean raining = weather == WeatherState.RAINY || weather == WeatherState.THUNDERSTORM;
        if (!raining) return;

        float fallSpeed = 30f;
        float rainArea  = 120f;

        for (int i = 0; i < RAIN_COUNT; i++) {
            rainY[i] -= fallSpeed * tpf;
            if (rainY[i] < -5f) {
                rainY[i] = 45f + rng.nextFloat() * 10f;
                rainX[i] = (rng.nextFloat() - 0.5f) * rainArea * 2f;
                rainZ[i] = (rng.nextFloat() - 0.5f) * rainArea * 2f;
            }
            com.jme3.scene.Spatial drop = rainNode.getChild(i);
            if (drop != null) drop.setLocalTranslation(rainX[i], rainY[i], rainZ[i]);
        }
    }

    // ── Build geometry ────────────────────────────────────────────────────────

    private void buildSun() {
        Sphere mesh = new Sphere(14, 14, 4.5f);
        sunGeo = new Geometry("sun", mesh);
        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.setColor("Color", new ColorRGBA(1.0f, 0.93f, 0.30f, 1f));
        sunGeo.setMaterial(mat);
        sunGeo.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
        rootNode.attachChild(sunGeo);
    }

    private void buildMoon() {
        Sphere mesh = new Sphere(10, 10, 3.0f);
        moonGeo = new Geometry("moon", mesh);
        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.setColor("Color", new ColorRGBA(0.88f, 0.90f, 0.96f, 1f));
        moonGeo.setMaterial(mat);
        moonGeo.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
        rootNode.attachChild(moonGeo);
    }

    private void buildClouds() {
        float[] altitudes = {32f, 34f, 36f, 33f, 35f, 37f, 32f, 34f, 36f, 33f, 35f, 37f, 34f, 33f};
        float[] widths    = {14f, 20f, 10f, 18f, 12f, 16f, 22f, 11f, 15f, 19f, 13f, 17f,  9f, 21f};
        float[] depths    = { 6f,  8f,  5f,  7f,  6f,  9f,  7f,  5f,  8f,  6f,  7f,  5f,  6f,  8f};

        for (int i = 0; i < CLOUD_COUNT; i++) {
            cloudX[i]     = (rng.nextFloat() - 0.5f) * 360f;
            cloudZ[i]     = (rng.nextFloat() - 0.5f) * 280f;
            cloudSpeed[i] = 2f + rng.nextFloat() * 3f;

            float w = widths[i], d = depths[i];
            Node cn = new Node("cloud_" + i);

            float[][] puffs = {
                {w,        2.0f, d,        0f,        0f,   0f},
                {w*0.55f,  2.8f, d*0.70f, -w*0.28f,  2.2f,  d*0.05f},
                {w*0.60f,  3.2f, d*0.65f,  w*0.22f,  2.5f, -d*0.10f},
                {w*0.40f,  2.5f, d*0.55f, -w*0.05f,  4.0f,  d*0.08f},
                {w*0.28f,  1.8f, d*0.45f,  w*0.38f,  1.5f,  d*0.30f},
            };

            for (float[] p : puffs) {
                Geometry geo = new Geometry("cloud_puff", new Box(p[0], p[1], p[2]));
                Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
                mat.setColor("Color", new ColorRGBA(0.96f, 0.97f, 1.00f, 0f));
                mat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
                geo.setMaterial(mat);
                geo.setQueueBucket(com.jme3.renderer.queue.RenderQueue.Bucket.Transparent);
                geo.setLocalTranslation(p[3], p[4], p[5]);
                cn.attachChild(geo);
            }

            cn.setLocalTranslation(cloudX[i], altitudes[i], cloudZ[i]);
            cloudNode.attachChild(cn);
        }

        cloudNode.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
        rootNode.attachChild(cloudNode);
    }

    private void buildRain() {
        float rainArea = 120f;
        for (int i = 0; i < RAIN_COUNT; i++) {
            rainX[i] = (rng.nextFloat() - 0.5f) * rainArea * 2f;
            rainY[i] = rng.nextFloat() * 50f;
            rainZ[i] = (rng.nextFloat() - 0.5f) * rainArea * 2f;

            Geometry drop = new Geometry("drop_" + i, new Box(0.025f, 0.45f, 0.025f));
            Material mat  = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
            mat.setColor("Color", new ColorRGBA(0.55f, 0.65f, 0.85f, 0.7f));
            mat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
            drop.setMaterial(mat);
            drop.setQueueBucket(com.jme3.renderer.queue.RenderQueue.Bucket.Transparent);
            drop.setLocalTranslation(rainX[i], rainY[i], rainZ[i]);
            rainNode.attachChild(drop);
        }
        rainNode.setCullHint(com.jme3.scene.Spatial.CullHint.Always);
        rainNode.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
        rootNode.attachChild(rainNode);
    }

    // ── Stars ─────────────────────────────────────────────────────────────────

    private void buildStars() {
        Random sr = new Random(99887766L); // fixed seed — same layout every session

        for (int i = 0; i < STAR_COUNT; i++) {
            // Random point on a sphere using spherical coordinates
            float theta = (float) (sr.nextFloat() * Math.PI * 2.0);   // azimuth  0..2π
            // Bias toward the upper hemisphere so stars stay above horizon
            float phi   = (float) (Math.acos(sr.nextFloat()));         // polar    0..π/2 (upper hemi)

            float x = STAR_RADIUS * FastMath.sin(phi) * FastMath.cos(theta);
            float y = STAR_RADIUS * FastMath.cos(phi);                 // always ≥ 0
            float z = STAR_RADIUS * FastMath.sin(phi) * FastMath.sin(theta);

            float halfExt = 0.25f + sr.nextFloat() * 0.25f; // 0.25–0.50
            Geometry star = new Geometry("star_" + i, new Box(halfExt, halfExt, halfExt));

            Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
            mat.setColor("Color", new ColorRGBA(0.95f, 0.95f, 1.0f, 0f)); // start invisible
            mat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
            star.setMaterial(mat);
            star.setQueueBucket(com.jme3.renderer.queue.RenderQueue.Bucket.Transparent);
            star.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
            star.setLocalTranslation(x, y, z);

            starMats.add(mat);
            starPhase[i] = sr.nextFloat() * FastMath.TWO_PI;           // random start phase
            starSpeed[i] = 1.5f + sr.nextFloat() * 1.5f;               // 1.5–3.0 rad/s → 2–4 s period
            starField.attachChild(star);
        }

        starField.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
        rootNode.attachChild(starField);
    }

    /**
     * Computes the target star alpha from dayTime, then applies per-star twinkle.
     *
     * Fade schedule:
     *   dayTime 0.80 → 0.85  fade IN  (dusk → early night)
     *   dayTime 0.85 → 0.15  fully visible
     *   dayTime 0.15 → 0.20  fade OUT (late night → dawn)
     */
    private void updateStars(float tpf) {
        starTime += tpf;

        float n = dayTime;
        float baseAlpha;
        if (n >= 0.85f || n < 0.15f) {
            // Fully visible in the middle of the night
            baseAlpha = 1.0f;
        } else if (n >= 0.80f) {
            // Fade in from dusk: 0.80 → 0.85
            baseAlpha = (n - 0.80f) / 0.05f;
        } else if (n < 0.20f && n >= 0.15f) {
            // Fade out toward dawn: 0.15 → 0.20
            baseAlpha = 1.0f - (n - 0.15f) / 0.05f;
        } else {
            // Daytime — invisible
            baseAlpha = 0f;
        }

        if (baseAlpha <= 0f) {
            // Hide the whole node cheaply when daytime
            starField.setCullHint(com.jme3.scene.Spatial.CullHint.Always);
            return;
        }
        starField.setCullHint(com.jme3.scene.Spatial.CullHint.Dynamic);

        for (int i = 0; i < STAR_COUNT; i++) {
            // Subtle twinkle: ±12% amplitude sine wave
            float twinkle = 1.0f + 0.12f * FastMath.sin(starTime * starSpeed[i] + starPhase[i]);
            float alpha = FastMath.clamp(baseAlpha * twinkle, 0f, 1f);
            starMats.get(i).setColor("Color", new ColorRGBA(0.95f, 0.95f, 1.0f, alpha));
        }
    }

    // ── Colour constants ──────────────────────────────────────────────────────

    private static final ColorRGBA NIGHT_SKY    = new ColorRGBA(0.02f, 0.02f, 0.08f, 1f);
    private static final ColorRGBA DAWN_SKY     = new ColorRGBA(0.60f, 0.35f, 0.18f, 1f);
    private static final ColorRGBA DAY_SKY      = new ColorRGBA(0.40f, 0.70f, 0.95f, 1f);
    private static final ColorRGBA SUNSET_SKY   = new ColorRGBA(0.85f, 0.42f, 0.12f, 1f);
    private static final ColorRGBA DUSK_SKY     = new ColorRGBA(0.08f, 0.04f, 0.20f, 1f);
    private static final ColorRGBA OVERCAST_SKY = new ColorRGBA(0.40f, 0.42f, 0.48f, 1f);
    private static final ColorRGBA LIGHTNING_SKY = new ColorRGBA(0.90f, 0.93f, 1.00f, 1f);

    // ── Helpers ───────────────────────────────────────────────────────────────

    private static ColorRGBA lerp(ColorRGBA a, ColorRGBA b, float t) {
        t = FastMath.clamp(t, 0f, 1f);
        return new ColorRGBA(
            a.r + (b.r - a.r) * t,
            a.g + (b.g - a.g) * t,
            a.b + (b.b - a.b) * t,
            1f);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * FastMath.clamp(t, 0f, 1f);
    }

    // ── Public queries ────────────────────────────────────────────────────────

    public boolean isDay()           { return dayTime > 0.20f && dayTime < 0.80f; }
    public boolean isNight()         { return !isDay(); }
    public boolean isRaining()       { return weather == WeatherState.RAINY
                                           || weather == WeatherState.THUNDERSTORM; }
    public float getDayTime()        { return dayTime; }
    public float getSunBrightness()  { return sunBrightness; }
    public com.jme3.math.Vector3f getSunWorldPosition() {
        return sunGeo.getWorldTranslation();
    }
}
