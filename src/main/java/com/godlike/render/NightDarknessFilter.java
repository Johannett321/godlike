package com.godlike.render;

import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.post.Filter;
import com.jme3.renderer.RenderManager;
import com.jme3.renderer.ViewPort;
import com.jme3.shader.VarType;

/**
 * Post-process filter that darkens the scene at night and creates warm torch
 * glow around house positions.
 */
public class NightDarknessFilter extends Filter {

    private float dayFactor = 1f;
    private float aspectRatio = 16f / 9f;
    private final float[] lightData = new float[24]; // 8 lights * [screenU, screenV, radius]
    private int numLights = 0;

    public NightDarknessFilter() {
        super("NightDarkness");
    }

    @Override
    protected Material getMaterial() {
        return material;
    }

    @Override
    protected void initFilter(AssetManager manager, RenderManager rm, ViewPort vp, int w, int h) {
        aspectRatio = (float) w / h;
        material = new Material(manager, "MatDefs/NightDarkness.j3md");
        material.setFloat("DayFactor", dayFactor);
        material.setFloat("AspectRatio", aspectRatio);
        material.setInt("NumLights", 0);
    }

    /** @param f 0 = full night, 1 = full day */
    public void setDayFactor(float f) {
        dayFactor = f;
        if (material != null) material.setFloat("DayFactor", dayFactor);
    }

    /**
     * Update house torch positions in screen UV space.
     * @param data flat array [u0,v0,r0, u1,v1,r1, ...] (max 8 lights)
     * @param count number of active lights
     */
    public void setLights(float[] data, int count) {
        numLights = Math.min(count, 8);
        if (material == null) return;
        material.setInt("NumLights", numLights);
        if (numLights > 0) {
            System.arraycopy(data, 0, lightData, 0, numLights * 3);
            material.setParam("LightData", VarType.FloatArray, lightData);
        }
    }
}
