package com.godlike.render;

import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.math.Vector2f;
import com.jme3.post.Filter;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;

/**
 * Screen-space god-rays (Crepuscular rays) filter.
 * Each frame, the sun's screen UV must be pushed in via {@link #update}.
 */
public class LightRaysFilter extends Filter {

    private float sunU         = 0.5f;
    private float sunV         = 0.5f;
    private float sunBrightness = 0f;
    private final float intensity;

    public LightRaysFilter(float intensity) {
        super("LightRays");
        this.intensity = intensity;
    }

    @Override
    protected Material getMaterial() {
        return material;
    }

    @Override
    protected void initFilter(AssetManager manager, RenderManager rm, ViewPort vp, int w, int h) {
        material = new Material(manager, "MatDefs/LightRays.j3md");
        material.setVector2("SunScreenPos", new Vector2f(sunU, sunV));
        material.setFloat("SunBrightness", sunBrightness);
        material.setFloat("Intensity", intensity);
    }

    /**
     * Call every frame from Main with the sun's projected screen position.
     *
     * @param u             sun screen U in [0,1] (x / viewport width)
     * @param v             sun screen V in [0,1] (y / viewport height)
     * @param brightness    0 = night / behind camera, 1 = full noon sun
     */
    public void update(float u, float v, float brightness) {
        sunU          = u;
        sunV          = v;
        sunBrightness = brightness;
        if (material != null) {
            material.setVector2("SunScreenPos", new Vector2f(u, v));
            material.setFloat("SunBrightness", brightness);
        }
    }
}
