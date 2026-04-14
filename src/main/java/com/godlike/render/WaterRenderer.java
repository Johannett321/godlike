package com.godlike.render;

import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Quad;
import com.jme3.math.FastMath;

/**
 * Renders an animated translucent water plane at the shallow-water surface level.
 * <p>
 * The plane covers the entire map. Where terrain rises above WATER_LEVEL the
 * opaque terrain geometry occludes the water (depth-tested, water writes no depth).
 * The wave animation and sun sparkle are computed entirely in the fragment shader
 * using analytical wave normals — no vertex subdivision is required.
 */
public class WaterRenderer {

    /** World-Y of the water surface — sits at the top of the shallow-water band. */
    public static final float WATER_LEVEL = 4.0f;

    private final Geometry waterGeo;
    private final Material waterMat;
    private float time = 0f;

    public WaterRenderer(AssetManager assetManager, Node rootNode) {
        int size = WorldMap.SIZE; // 129
        float half = size / 2f;

        // Flat quad rotated to lie in the XZ plane
        Quad quad = new Quad(size, size);
        waterGeo = new Geometry("water_plane", quad);
        waterGeo.setLocalRotation(
            new Quaternion().fromAngleAxis(-FastMath.HALF_PI, Vector3f.UNIT_X));
        // After rotation the quad spans (0,0,0)→(size,0,-size); centre it over the map.
        waterGeo.setLocalTranslation(-half, WATER_LEVEL, half);

        waterMat = new Material(assetManager, "MatDefs/Water.j3md");
        waterMat.setVector3("SunDir", Vector3f.UNIT_Y);
        waterMat.setFloat("SunBrightness", 1.0f);
        waterMat.setFloat("Time", 0f);
        waterMat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
        waterMat.getAdditionalRenderState().setDepthWrite(false);
        waterMat.getAdditionalRenderState().setFaceCullMode(RenderState.FaceCullMode.Off);

        waterGeo.setMaterial(waterMat);
        waterGeo.setQueueBucket(RenderQueue.Bucket.Transparent);
        waterGeo.setShadowMode(RenderQueue.ShadowMode.Off);

        rootNode.attachChild(waterGeo);
    }

    /**
     * Called every frame. Advances the wave-animation timer and syncs sun parameters.
     *
     * @param tpf        seconds since last frame
     * @param sunDir     current sun light direction (toward scene, from DirectionalLight)
     * @param brightness normalised sun brightness 0–1 from SkySystem
     */
    public void update(float tpf, Vector3f sunDir, float brightness) {
        time += tpf;
        waterMat.setFloat("Time", time);
        // Shader expects direction FROM scene TOWARD sun (negate the light direction)
        waterMat.setVector3("SunDir", sunDir.negate());
        waterMat.setFloat("SunBrightness", brightness);
    }

    public void destroy() {
        if (waterGeo != null) waterGeo.removeFromParent();
    }
}
