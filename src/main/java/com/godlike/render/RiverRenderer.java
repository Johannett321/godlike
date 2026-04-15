package com.godlike.render;

import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.ColorRGBA;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Quad;

/**
 * Renders rivers as flat translucent water quads placed directly on the terrain
 * surface. Heights are never modified — the quads follow the terrain contour,
 * creating the appearance of water streams flowing over the landscape.
 */
public class RiverRenderer {

    // Slightly larger than 1 tile so adjacent quads overlap and hide seams
    private static final float QUAD_SIZE = 1.08f;
    // How high above the terrain surface the quad floats (avoids z-fighting)
    private static final float SURFACE_OFFSET = 0.12f;

    private final AssetManager assetManager;
    private final Node sceneNode;
    private final TerrainRenderer terrainRenderer;
    private final WorldMap world;

    public RiverRenderer(AssetManager assetManager, Node sceneNode,
                         TerrainRenderer terrainRenderer, WorldMap world) {
        this.assetManager    = assetManager;
        this.sceneNode       = sceneNode;
        this.terrainRenderer = terrainRenderer;
        this.world           = world;
    }

    /** Places water quads on every river tile recorded in the WorldMap. */
    public void buildAll() {
        int half = world.getSize() / 2;

        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.setColor("Color", new ColorRGBA(0.15f, 0.52f, 0.90f, 0.62f));
        mat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
        mat.getAdditionalRenderState().setDepthWrite(false);

        Node riverNode = new Node("rivers");
        riverNode.setQueueBucket(RenderQueue.Bucket.Transparent);
        riverNode.setShadowMode(RenderQueue.ShadowMode.Off);

        for (int[] tile : world.getRiverTiles()) {
            int tx = tile[0], tz = tile[1];
            float wx = tx - half;
            float wz = tz - half;
            float wy = terrainRenderer.getHeightAt(wx, wz) + SURFACE_OFFSET;

            // Quad lies in the XZ plane; rotate it from XY (jME default) to XZ
            Geometry quad = new Geometry("river_" + tx + "_" + tz,
                                         new Quad(QUAD_SIZE, QUAD_SIZE));
            quad.setMaterial(mat);
            quad.setQueueBucket(RenderQueue.Bucket.Transparent);
            quad.setShadowMode(RenderQueue.ShadowMode.Off);

            // Rotate quad to lie flat (Quad is in XY by default)
            quad.rotate(-com.jme3.math.FastMath.HALF_PI, 0, 0);
            // Centre the quad on the tile
            quad.setLocalTranslation(wx - QUAD_SIZE / 2f, wy, wz + QUAD_SIZE / 2f);

            riverNode.attachChild(quad);
        }

        sceneNode.attachChild(riverNode);
    }
}
