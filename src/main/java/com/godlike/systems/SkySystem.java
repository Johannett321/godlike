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

import java.util.Random;

/**
 * Manages the day/night cycle, sun, moon, clouds, weather, and rain.
 *
 * Day cycle: ~6 real minutes per full day.
 * Weather: transitions between CLEAR, PARTLY_CLOUDY, OVERCAST, RAINY.
 */
public class SkySystem {

    // ── Time ─────────────────────────────────────────────────────────────────
    private static final float DAY_DURATION = 360f; // seconds per full day
    private static final float TWO_PI = FastMath.TWO_PI;

    private float dayTime = 0.25f; // start at dawn (0=midnight, 0.25=dawn, 0.5=noon, 0.75=dusk)

    // ── Weather ───────────────────────────────────────────────────────────────
    private enum WeatherState { CLEAR, PARTLY_CLOUDY, OVERCAST, RAINY }
    private WeatherState weather = WeatherState.CLEAR;
    private float weatherTimer = 0f;
    private float nextWeatherChange = 120f; // 2 minutes to start
    private final Random rng = new Random(54321L);

    // ── Orbit ─────────────────────────────────────────────────────────────────
    private static final float ORBIT_RADIUS = 280f;
    private static final float ORBIT_TILT = 0.35f; // slight north-south tilt

    // ── Scene refs ────────────────────────────────────────────────────────────
    private final AssetManager assetManager;
    private final Node rootNode;
    private final ViewPort viewPort;
    private final AmbientLight ambientLight;
    private final DirectionalLight sunLight;

    // ── Sky brightness (updated each frame) ──────────────────────────────────
    private float sunBrightness = 1f;

    // ── Geometry ──────────────────────────────────────────────────────────────
    private Geometry sunGeo;
    private Geometry moonGeo;
    private final Node cloudNode = new Node("clouds");
    private final Node rainNode  = new Node("rain");

    private static final int CLOUD_COUNT = 14;
    private static final int RAIN_COUNT  = 350;

    private final float[] cloudX = new float[CLOUD_COUNT];
    private final float[] cloudZ = new float[CLOUD_COUNT];
    private final float[] cloudSpeed = new float[CLOUD_COUNT];

    private final float[] rainX = new float[RAIN_COUNT];
    private final float[] rainY = new float[RAIN_COUNT];
    private final float[] rainZ = new float[RAIN_COUNT];
    private float targetCloudOpacity = 0f;
    private float currentCloudOpacity = 0f;

    public SkySystem(AssetManager assetManager, Node rootNode, ViewPort viewPort,
                     AmbientLight ambientLight, DirectionalLight sunLight) {
        this.assetManager = assetManager;
        this.rootNode = rootNode;
        this.viewPort = viewPort;
        this.ambientLight = ambientLight;
        this.sunLight = sunLight;

        buildSun();
        buildMoon();
        buildClouds();
        buildRain();
    }

    // ── Main update ───────────────────────────────────────────────────────────

    public void update(float tpf) {
        dayTime = (dayTime + tpf / DAY_DURATION) % 1f;
        float angle = dayTime * TWO_PI; // 0 = midnight, π/2 = dawn, π = noon, 3π/2 = dusk

        updateSunMoon(angle);
        updateSkyColor(angle);
        updateWeather(tpf, angle);
        updateClouds(tpf);
        updateRain(tpf);
    }

    // ── Sun & Moon ────────────────────────────────────────────────────────────

    private void updateSunMoon(float angle) {
        // Sun orbits: rises at angle=π/2 (east), peaks at π (south), sets at 3π/2 (west)
        float sunAngle = angle - FastMath.HALF_PI; // shift so noon = top
        float sx = FastMath.cos(sunAngle) * ORBIT_RADIUS;
        float sy = FastMath.sin(sunAngle) * ORBIT_RADIUS;
        float sz = sunAngle * ORBIT_TILT * 0f + ORBIT_RADIUS * 0.15f; // slight z offset

        sunGeo.setLocalTranslation(sx, sy, sz);
        sunGeo.setCullHint(sy > -20f ? com.jme3.scene.Spatial.CullHint.Dynamic
                                     : com.jme3.scene.Spatial.CullHint.Always);

        // Moon is opposite
        moonGeo.setLocalTranslation(-sx, -sy, -sz);
        moonGeo.setCullHint(sy < 20f ? com.jme3.scene.Spatial.CullHint.Dynamic
                                     : com.jme3.scene.Spatial.CullHint.Always);

        // Sun drives the directional light direction (from sun toward origin)
        if (sy > 0) {
            sunLight.setDirection(new Vector3f(-sx, -sy, -sz).normalizeLocal());
        }
    }

    private void updateSkyColor(float angle) {
        // angle: 0=midnight, π/2=dawn, π=noon, 3π/2=dusk
        float normalized = dayTime; // 0-1

        ColorRGBA sky;
        float sunBrightness;

        if (normalized < 0.20f) {          // night → pre-dawn
            float t = normalized / 0.20f;
            sky = lerp(NIGHT_SKY, DAWN_SKY, t);
            sunBrightness = lerp(0.05f, 0.3f, t);
        } else if (normalized < 0.30f) {   // dawn
            float t = (normalized - 0.20f) / 0.10f;
            sky = lerp(DAWN_SKY, DAY_SKY, t);
            sunBrightness = lerp(0.3f, 1.0f, t);
        } else if (normalized < 0.70f) {   // day
            sky = DAY_SKY;
            sunBrightness = 1.0f;
        } else if (normalized < 0.75f) {   // sunset (brief orange flash)
            float t = (normalized - 0.70f) / 0.05f;
            ColorRGBA SUNSET = new ColorRGBA(0.85f, 0.42f, 0.12f, 1f);
            sky = lerp(DAY_SKY, SUNSET, t);
            sunBrightness = lerp(1.0f, 0.6f, t);
        } else if (normalized < 0.80f) {   // twilight: orange → dark indigo
            float t = (normalized - 0.75f) / 0.05f;
            ColorRGBA SUNSET = new ColorRGBA(0.85f, 0.42f, 0.12f, 1f);
            sky = lerp(SUNSET, DUSK_SKY, t);
            sunBrightness = lerp(0.6f, 0.15f, t);
        } else {                            // night
            float t = (normalized - 0.80f) / 0.20f;
            sky = lerp(DUSK_SKY, NIGHT_SKY, t);
            sunBrightness = lerp(0.15f, 0.05f, t);
        }

        // Darken sky during overcast/rain
        float weatherDarken = switch (weather) {
            case CLEAR         -> 0f;
            case PARTLY_CLOUDY -> 0.15f;
            case OVERCAST      -> 0.30f;
            case RAINY         -> 0.45f;
        };
        sky = lerp(sky, OVERCAST_SKY, weatherDarken);

        this.sunBrightness = sunBrightness;
        viewPort.setBackgroundColor(sky);

        // Ambient light tracks sky brightness
        float ambient = FastMath.clamp(sunBrightness * 0.45f, 0.04f, 0.45f);
        ambientLight.setColor(new ColorRGBA(ambient, ambient * 0.95f, ambient * 0.85f, 1f));

        // Sun light intensity
        float sunI = FastMath.clamp(sunBrightness * (1f - weatherDarken * 0.7f), 0f, 1f);
        sunLight.setColor(new ColorRGBA(sunI, sunI * 0.92f, sunI * 0.80f, 1f));
    }

    // ── Weather ───────────────────────────────────────────────────────────────

    private void updateWeather(float tpf, float angle) {
        weatherTimer += tpf;
        if (weatherTimer < nextWeatherChange) return;
        weatherTimer = 0f;
        nextWeatherChange = 90f + rng.nextFloat() * 150f; // 1.5–4 minutes

        // Pick next weather (biased toward clear/partly-cloudy)
        int roll = rng.nextInt(10);
        weather = switch (roll) {
            case 0, 1, 2, 3 -> WeatherState.CLEAR;
            case 4, 5, 6    -> WeatherState.PARTLY_CLOUDY;
            case 7, 8       -> WeatherState.OVERCAST;
            default         -> WeatherState.RAINY;
        };

        targetCloudOpacity = switch (weather) {
            case CLEAR         -> 0.0f;
            case PARTLY_CLOUDY -> 0.5f;
            case OVERCAST      -> 0.85f;
            case RAINY         -> 1.0f;
        };

        rainNode.setCullHint(weather == WeatherState.RAINY
                ? com.jme3.scene.Spatial.CullHint.Dynamic
                : com.jme3.scene.Spatial.CullHint.Always);
    }

    // ── Clouds ────────────────────────────────────────────────────────────────

    private void updateClouds(float tpf) {
        // Smoothly adjust cloud visibility
        currentCloudOpacity = lerp(currentCloudOpacity, targetCloudOpacity, tpf * 0.3f);

        for (int i = 0; i < CLOUD_COUNT; i++) {
            cloudX[i] += cloudSpeed[i] * tpf;
            if (cloudX[i] > 180f) cloudX[i] = -180f;

            com.jme3.scene.Spatial cloud = cloudNode.getChild(i);
            if (cloud instanceof Node cn) {
                cn.setLocalTranslation(cloudX[i], cn.getLocalTranslation().y, cloudZ[i]);
                // Update alpha on ALL puff geometries
                for (int j = 0; j < cn.getQuantity(); j++) {
                    if (cn.getChild(j) instanceof Geometry geo) {
                        geo.getMaterial().setColor("Color",
                                new ColorRGBA(0.96f, 0.97f, 1.00f, currentCloudOpacity));
                    }
                }
            }
        }
    }

    // ── Rain ──────────────────────────────────────────────────────────────────

    private void updateRain(float tpf) {
        if (weather != WeatherState.RAINY) return;

        float fallSpeed = 30f;
        float rainArea = 120f;

        for (int i = 0; i < RAIN_COUNT; i++) {
            rainY[i] -= fallSpeed * tpf;
            if (rainY[i] < -5f) {
                // Reset to top with random XZ position
                rainY[i] = 45f + rng.nextFloat() * 10f;
                rainX[i] = (rng.nextFloat() - 0.5f) * rainArea * 2f;
                rainZ[i] = (rng.nextFloat() - 0.5f) * rainArea * 2f;
            }

            com.jme3.scene.Spatial drop = rainNode.getChild(i);
            if (drop != null) {
                drop.setLocalTranslation(rainX[i], rainY[i], rainZ[i]);
            }
        }
    }

    // ── Build geometry ────────────────────────────────────────────────────────

    private void buildSun() {
        Sphere mesh = new Sphere(14, 14, 4.5f);
        sunGeo = new Geometry("sun", mesh);
        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.setColor("Color", new ColorRGBA(1.0f, 0.93f, 0.30f, 1f));
        sunGeo.setMaterial(mat);
        rootNode.attachChild(sunGeo);
        sunGeo.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
    }

    private void buildMoon() {
        Sphere mesh = new Sphere(10, 10, 3.0f);
        moonGeo = new Geometry("moon", mesh);
        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.setColor("Color", new ColorRGBA(0.88f, 0.90f, 0.96f, 1f));
        moonGeo.setMaterial(mat);
        rootNode.attachChild(moonGeo);
        moonGeo.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
    }

    private void buildClouds() {
        float[] altitudes = {32f, 34f, 36f, 33f, 35f, 37f, 32f, 34f, 36f, 33f, 35f, 37f, 34f, 33f};
        float[] widths    = {14f, 20f, 10f, 18f, 12f, 16f, 22f, 11f, 15f, 19f, 13f, 17f, 9f, 21f};
        float[] depths    = { 6f,  8f,  5f,  7f,  6f,  9f,  7f,  5f,  8f,  6f,  7f,  5f, 6f,  8f};

        for (int i = 0; i < CLOUD_COUNT; i++) {
            cloudX[i] = (rng.nextFloat() - 0.5f) * 360f;
            cloudZ[i] = (rng.nextFloat() - 0.5f) * 280f;
            cloudSpeed[i] = 2f + rng.nextFloat() * 3f; // 2–5 units/sec

            float w = widths[i], d = depths[i];
            Node cloudNode2 = new Node("cloud_" + i);

            // Build a multi-puff cloud so it looks organic instead of a flat box
            // Each cloud = 1 wide base + 3–4 smaller rounded puffs at varying offsets
            float[][] puffs = {
                // {halfW, halfH, halfD, offX, offY, offZ}
                {w,       2.0f, d,       0f,          0f,   0f},           // wide flat base
                {w*0.55f, 2.8f, d*0.70f, -w*0.28f,   2.2f,  d*0.05f},     // left puff
                {w*0.60f, 3.2f, d*0.65f,  w*0.22f,   2.5f, -d*0.10f},     // right puff
                {w*0.40f, 2.5f, d*0.55f, -w*0.05f,   4.0f,  d*0.08f},     // top center
                {w*0.28f, 1.8f, d*0.45f,  w*0.38f,   1.5f,  d*0.30f},     // side blob
            };

            for (float[] p : puffs) {
                Geometry geo = new Geometry("cloud_puff", new Box(p[0], p[1], p[2]));
                Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
                mat.setColor("Color", new ColorRGBA(0.96f, 0.97f, 1.00f, 0f));
                mat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
                geo.setMaterial(mat);
                geo.setQueueBucket(com.jme3.renderer.queue.RenderQueue.Bucket.Transparent);
                geo.setLocalTranslation(p[3], p[4], p[5]);
                cloudNode2.attachChild(geo);
            }

            cloudNode2.setLocalTranslation(cloudX[i], altitudes[i], cloudZ[i]);
            cloudNode.attachChild(cloudNode2);
        }

        rootNode.attachChild(cloudNode);
        cloudNode.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
    }

    private void buildRain() {
        float rainArea = 120f;

        for (int i = 0; i < RAIN_COUNT; i++) {
            rainX[i] = (rng.nextFloat() - 0.5f) * rainArea * 2f;
            rainY[i] = rng.nextFloat() * 50f;
            rainZ[i] = (rng.nextFloat() - 0.5f) * rainArea * 2f;

            Box mesh = new Box(0.025f, 0.45f, 0.025f);
            Geometry drop = new Geometry("drop_" + i, mesh);
            Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
            mat.setColor("Color", new ColorRGBA(0.55f, 0.65f, 0.85f, 0.7f));
            mat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
            drop.setMaterial(mat);
            drop.setQueueBucket(com.jme3.renderer.queue.RenderQueue.Bucket.Transparent);
            drop.setLocalTranslation(rainX[i], rainY[i], rainZ[i]);
            rainNode.attachChild(drop);
        }

        rainNode.setCullHint(com.jme3.scene.Spatial.CullHint.Always); // hidden until rain
        rootNode.attachChild(rainNode);
        rainNode.setShadowMode(com.jme3.renderer.queue.RenderQueue.ShadowMode.Off);
    }

    // ── Sky colour constants ──────────────────────────────────────────────────

    private static final ColorRGBA NIGHT_SKY    = new ColorRGBA(0.02f, 0.02f, 0.08f, 1f);
    private static final ColorRGBA DAWN_SKY     = new ColorRGBA(0.60f, 0.35f, 0.18f, 1f);
    private static final ColorRGBA DAY_SKY      = new ColorRGBA(0.40f, 0.70f, 0.95f, 1f);
    private static final ColorRGBA DUSK_SKY     = new ColorRGBA(0.08f, 0.04f, 0.20f, 1f); // dark indigo — goes directly to night
    private static final ColorRGBA OVERCAST_SKY = new ColorRGBA(0.40f, 0.42f, 0.48f, 1f);

    // ── Interpolation helpers ─────────────────────────────────────────────────

    private static ColorRGBA lerp(ColorRGBA a, ColorRGBA b, float t) {
        t = FastMath.clamp(t, 0f, 1f);
        return new ColorRGBA(
            a.r + (b.r - a.r) * t,
            a.g + (b.g - a.g) * t,
            a.b + (b.b - a.b) * t,
            1f
        );
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * FastMath.clamp(t, 0f, 1f);
    }

    /** Returns true during daylight hours (sun above horizon). */
    public boolean isDay() {
        return dayTime > 0.20f && dayTime < 0.80f;
    }

    public boolean isNight()        { return dayTime < 0.20f || dayTime > 0.80f; }
    public boolean isRaining()      { return weather == WeatherState.RAINY; }
    public float getDayTime()       { return dayTime; }
    public float getSunBrightness() { return sunBrightness; }
}
