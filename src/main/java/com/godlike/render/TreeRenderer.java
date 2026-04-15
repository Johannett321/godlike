package com.godlike.render;

import com.godlike.world.TileType;
import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.effect.ParticleEmitter;
import com.jme3.effect.ParticleMesh;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Box;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;

/**
 * Manages tree geometry for FOREST tiles.
 *
 * Trees are tracked per tile so they can be individually removed when a
 * carpenter chops them. A stump remains and the tile regrows into a full
 * tree after REGROW_TIME seconds.
 */
public class TreeRenderer {

    private static final float REGROW_TIME = 300f; // seconds until stump becomes a full tree (5 min)
    private static final ColorRGBA TRUNK_COLOR  = new ColorRGBA(0.42f, 0.26f, 0.10f, 1f);
    private static final ColorRGBA CANOPY_COLOR = new ColorRGBA(0.22f, 0.55f, 0.18f, 1f);
    private static final ColorRGBA CANOPY_DARK  = new ColorRGBA(0.16f, 0.42f, 0.12f, 1f);
    private static final ColorRGBA STUMP_COLOR  = new ColorRGBA(0.35f, 0.20f, 0.08f, 1f);

    private final AssetManager assetManager;
    private final Node parentNode;
    private final TerrainRenderer terrainRenderer;
    private final WorldMap world;

    // key = tileX + tileZ * WorldMap.SIZE
    private final Map<Integer, Node>  treeNodes   = new HashMap<>();
    private final Map<Integer, Node>  stumpNodes  = new HashMap<>();
    private final Map<Integer, Float> regrowTimers = new HashMap<>(); // counts up to REGROW_TIME

    // Per-tile scale/offset recorded at build time so regrowing trees look the same
    private final Map<Integer, Float>   treeScales  = new HashMap<>();
    private final Map<Integer, float[]> treeOffsets = new HashMap<>(); // [offsetX, offsetZ]
    private final Map<Integer, Boolean> treeVariant = new HashMap<>(); // canopy colour choice

    public TreeRenderer(AssetManager assetManager, Node parentNode,
                        TerrainRenderer terrainRenderer, WorldMap world) {
        this.assetManager = assetManager;
        this.parentNode = parentNode;
        this.terrainRenderer = terrainRenderer;
        this.world = world;
    }

    // ── Initial build ─────────────────────────────────────────────────────────

    /** Scans all FOREST tiles and places tree geometry. Call once after terrain is built. */
    public void buildTrees() {
        int size = world.getSize();
        int half = size / 2;
        Random rng = new Random(42L);

        for (int x = 0; x < size; x++) {
            for (int z = 0; z < size; z++) {
                var tile = world.getTile(x, z);

                // Consume RNG state whether we place a tree or not, so tiles that
                // later regrow use the same deterministic offset/scale as originally.
                float offX   = (rng.nextFloat() - 0.5f) * 0.4f;
                float offZ   = (rng.nextFloat() - 0.5f) * 0.4f;
                float scale  = 0.75f + rng.nextFloat() * 0.5f;
                boolean dark = rng.nextBoolean();

                if (tile == null || tile.type != TileType.FOREST) continue;

                int key = key(x, z);
                treeScales.put(key, scale);
                treeOffsets.put(key, new float[]{offX, offZ});
                treeVariant.put(key, dark);

                Node node = buildFullTree(scale, dark);
                float worldX = x - half + offX;
                float worldZ2 = z - half + offZ;
                float groundY = terrainRenderer.getHeightAt(worldX, worldZ2);
                node.setLocalTranslation(worldX, groundY, worldZ2);

                treeNodes.put(key, node);
                parentNode.attachChild(node);
            }
        }
    }

    // ── Chopping ──────────────────────────────────────────────────────────────

    /**
     * Called by VillagerAI when a carpenter begins chopping this tile.
     * Removes the full tree, places a stump, and starts the regrowth timer.
     */
    public void chopTree(int tileX, int tileZ) {
        int key = key(tileX, tileZ);

        // Remove full tree
        Node tree = treeNodes.remove(key);
        if (tree != null) tree.removeFromParent();

        // Mark tile as chopped
        var tile = world.getTile(tileX, tileZ);
        if (tile != null) tile.type = TileType.CHOPPED_FOREST;

        // Place stump if not already there
        if (!stumpNodes.containsKey(key)) {
            float[] off = treeOffsets.getOrDefault(key, new float[]{0f, 0f});
            float scale  = treeScales.getOrDefault(key, 1f);
            int half = world.getSize() / 2;
            float worldX = tileX - half + off[0];
            float worldZ = tileZ - half + off[1];
            float groundY = terrainRenderer.getHeightAt(worldX, worldZ);

            Node stump = buildStump(scale);
            stump.setLocalTranslation(worldX, groundY, worldZ);
            stumpNodes.put(key, stump);
            parentNode.attachChild(stump);
        }

        // Start / reset regrowth timer
        regrowTimers.put(key, 0f);
    }

    // ── Per-frame update ──────────────────────────────────────────────────────

    /** Advance regrowth timers and respawn trees when ready. */
    public void update(float tpf) {
        Iterator<Map.Entry<Integer, Float>> it = regrowTimers.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Integer, Float> entry = it.next();
            float newTime = entry.getValue() + tpf;

            if (newTime >= REGROW_TIME) {
                it.remove();
                int key = entry.getKey();
                regrow(key);
            } else {
                entry.setValue(newTime);
            }
        }
    }

    // ── Chop particles ────────────────────────────────────────────────────────

    /**
     * Spawns a brief burst of wood-chip particles at the given tile's world position.
     * Called on each axe-chop impact via the VillagerAI onChopImpact callback.
     */
    public void spawnChopParticles(int tileX, int tileZ) {
        int half = world.getSize() / 2;
        float[] off = treeOffsets.getOrDefault(key(tileX, tileZ), new float[]{0f, 0f});
        float worldX = tileX - half + off[0];
        float worldZ = tileZ - half + off[1];
        float groundY = terrainRenderer.getHeightAt(worldX, worldZ);

        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Particle.j3md");
        mat.setTexture("Texture", assetManager.loadTexture("Common/Textures/dot.png"));
        mat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
        mat.getAdditionalRenderState().setDepthWrite(false);

        ParticleEmitter emitter = new ParticleEmitter("chopBurst", ParticleMesh.Type.Triangle, 20);
        emitter.setMaterial(mat);
        emitter.setStartColor(new ColorRGBA(0.55f, 0.35f, 0.15f, 1.0f)); // warm wood brown
        emitter.setEndColor(  new ColorRGBA(0.30f, 0.20f, 0.05f, 0.0f)); // dark, fully transparent
        emitter.setStartSize(0.10f);
        emitter.setEndSize(0.04f);
        emitter.setGravity(0f, 6f, 0f);   // chips fall quickly
        emitter.setLowLife(0.4f);
        emitter.setHighLife(0.8f);
        emitter.getParticleInfluencer().setInitialVelocity(new Vector3f(0f, 3.5f, 0f));
        emitter.getParticleInfluencer().setVelocityVariation(1.0f); // wide random spread
        emitter.setNumParticles(20);
        emitter.setParticlesPerSec(0); // burst only, no continuous emission
        emitter.setLocalTranslation(worldX, groundY + 0.6f, worldZ); // at trunk height

        parentNode.attachChild(emitter);
        emitter.emitAllParticles(); // fire burst immediately

        // Detach after all particles are dead (max lifetime + small buffer)
        new java.util.Timer(true).schedule(new java.util.TimerTask() {
            @Override public void run() {
                emitter.removeFromParent();
            }
        }, 1000); // 0.8s max life + 0.2s buffer
    }

    // ── Private helpers ───────────────────────────────────────────────────────

    private void regrow(int key) {
        int tileX = key % world.getSize();
        int tileZ = key / world.getSize();

        // Remove stump
        Node stump = stumpNodes.remove(key);
        if (stump != null) stump.removeFromParent();

        // Restore tile type
        var tile = world.getTile(tileX, tileZ);
        if (tile != null) tile.type = TileType.FOREST;

        // Place full tree
        float[] off   = treeOffsets.getOrDefault(key, new float[]{0f, 0f});
        float scale   = treeScales.getOrDefault(key, 1f);
        boolean dark  = treeVariant.getOrDefault(key, false);
        int half      = world.getSize() / 2;
        float worldX  = tileX - half + off[0];
        float worldZ  = tileZ - half + off[1];
        float groundY = terrainRenderer.getHeightAt(worldX, worldZ);

        Node node = buildFullTree(scale, dark);
        node.setLocalTranslation(worldX, groundY, worldZ);
        treeNodes.put(key, node);
        parentNode.attachChild(node);
    }

    private Node buildFullTree(float scale, boolean darkCanopy) {
        Node tree = new Node("tree");
        ColorRGBA canopyCol = darkCanopy ? CANOPY_DARK : CANOPY_COLOR;

        float tw = 0.07f * scale, th = 0.30f * scale;
        Geometry trunk = box(tw, th, tw, TRUNK_COLOR, "trunk");
        trunk.setLocalTranslation(0, th, 0);
        tree.attachChild(trunk);

        float cw = 0.38f * scale, ch = 0.28f * scale;
        Geometry canopy = box(cw, ch, cw, canopyCol, "canopy");
        canopy.setLocalTranslation(0, 2 * th + ch, 0);
        tree.attachChild(canopy);

        float tw2 = cw * 0.65f, th2 = ch * 0.75f;
        Geometry top = box(tw2, th2, tw2, canopyCol, "top");
        top.setLocalTranslation(0, 2 * th + 2 * ch + th2, 0);
        tree.attachChild(top);

        return tree;
    }

    private Node buildStump(float scale) {
        Node stump = new Node("stump");

        // Short flat base
        float sw = 0.12f * scale, sh = 0.10f * scale;
        Geometry base = box(sw, sh, sw, STUMP_COLOR, "stump_base");
        base.setLocalTranslation(0, sh, 0);
        stump.attachChild(base);

        // Slightly lighter cut surface on top
        Geometry top = box(sw * 0.9f, 0.015f, sw * 0.9f,
                new ColorRGBA(0.55f, 0.38f, 0.18f, 1f), "stump_top");
        top.setLocalTranslation(0, sh * 2 + 0.015f, 0);
        stump.attachChild(top);

        return stump;
    }

    private Geometry box(float hx, float hy, float hz, ColorRGBA color, String name) {
        Box mesh = new Box(hx, hy, hz);
        Geometry geo = new Geometry(name, mesh);
        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.setColor("Color", color);
        geo.setMaterial(mat);
        return geo;
    }

    private int key(int x, int z) {
        return x + z * world.getSize();
    }
}
