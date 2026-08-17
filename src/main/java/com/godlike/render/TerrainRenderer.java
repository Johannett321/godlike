package com.godlike.render;

import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Node;
import com.jme3.terrain.geomipmap.TerrainQuad;
import com.jme3.terrain.heightmap.AbstractHeightMap;
import com.jme3.terrain.heightmap.HeightMap;

/**
 * Wraps a jMonkeyEngine TerrainQuad with Godus-style elevation colouring.
 *
 * The terrace / strata look is achieved in the vertex colour approach:
 * we assign a colour per vertex based on quantised height bands.
 * A simpler fallback uses the built-in Terrain material with a colour gradient.
 */
public class TerrainRenderer {

    /** How many world units tall the terrain is — must match WorldMap.HEIGHT_SCALE. */
    public static final float HEIGHT_SCALE = 20f;

    private TerrainQuad terrain;
    private Material terrainMat;
    private final WorldMap world;
    private final AssetManager assetManager;
    private final Node parentNode;

    public TerrainRenderer(WorldMap world, AssetManager assetManager, Node parentNode) {
        this.world = world;
        this.assetManager = assetManager;
        this.parentNode = parentNode;
    }

    public void build() {
        int size = world.getSize(); // 129

        // Convert 0-1 heights to jMonkeyEngine's expected 0-HEIGHT_SCALE range
        float[] rawHeights = world.getHeightArray();
        float[] scaledHeights = new float[rawHeights.length];
        for (int i = 0; i < rawHeights.length; i++) {
            scaledHeights[i] = rawHeights[i] * HEIGHT_SCALE;
        }

        // TerrainQuad(name, patchSize, size, heightmap)
        terrain = new TerrainQuad("terrain", 33, size, scaledHeights);

        // Centre the terrain around origin so camera panning feels natural
        terrain.setLocalTranslation(0, 0, 0);

        // Build the toon elevation material
        Material mat = buildElevationMaterial();
        terrain.setMaterial(mat);
        terrain.setShadowMode(RenderQueue.ShadowMode.Receive);

        parentNode.attachChild(terrain);
    }

    /**
     * Rebuilds the terrain after height edits.
     * Called by TerrainBrush after modifying the WorldMap height data.
     */
    public void rebuildHeights() {
        if (terrain == null) return;
        // Detach old terrain and rebuild completely — simplest correct approach for TerrainQuad
        parentNode.detachChild(terrain);
        terrain = null;
        build();
    }

    /**
     * Returns the world-space Y at a given tile coordinate using the terrain's
     * actual geometry (for placing objects on the surface).
     */
    public float getHeightAt(float worldX, float worldZ) {
        if (terrain == null) return 0f;
        // Clamp to terrain bounds — TerrainQuad returns NaN for out-of-range coords,
        // which propagates to geometry world bounds and crashes the shadow queue sort.
        float limit = (terrain.getTerrainSize() - 1) / 2f;
        worldX = Math.max(-limit, Math.min(limit, worldX));
        worldZ = Math.max(-limit, Math.min(limit, worldZ));
        float h = terrain.getHeight(new com.jme3.math.Vector2f(worldX, worldZ));
        return Float.isNaN(h) ? 0f : h;
    }

    public TerrainQuad getTerrain() { return terrain; }

    /**
     * Applies a river-mask texture to the terrain shader. Each pixel's red channel
     * is 1.0 on river tiles and 0.0 elsewhere; the shader blends those tiles to blue.
     */
    public void setRiverMask(com.jme3.texture.Texture2D mask) {
        if (terrainMat != null) {
            terrainMat.setTexture("RiverMask", mask);
        }
    }

    public void setSunDirection(Vector3f dir, float brightness) {
        if (terrainMat != null) {
            // SunDir in shader = direction FROM scene toward sun (negate the light direction)
            terrainMat.setVector3("SunDir", dir.negate());
            terrainMat.setFloat("SunBrightness", brightness);
        }
    }

    // ── Materials ─────────────────────────────────────────────────────────────

    /**
     * Uses jme3's built-in Terrain/Default material with fake-lighting off,
     * and a single flat colour per elevation band.
     *
     * For a richer look we use jme3's Unshaded material and drive all colouring
     * through a custom GLSL shader (Shaders/TerrainToon.vert/.frag).
     */
    private Material buildElevationMaterial() {
        // Use a simple Unshaded material with the terrain colour texture approach.
        // We rely on a custom shader for the toon + terrace look.
        Material mat;
        try {
            mat = new Material(assetManager, "MatDefs/TerrainToon.j3md");
            mat.setFloat("HeightScale", HEIGHT_SCALE);
            // Set defaults so the shader has valid values before SkySystem sets them
            mat.setVector3("SunDir", new Vector3f(-0.6f, -1.0f, -0.5f).normalizeLocal());
            mat.setFloat("SunBrightness", 1.0f);
        } catch (Exception e) {
            // Fallback: plain green unshaded
            mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
            mat.setColor("Color", new ColorRGBA(0.35f, 0.65f, 0.25f, 1f));
        }
        this.terrainMat = mat;
        return mat;
    }
}
