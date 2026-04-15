package com.godlike.render;

import com.godlike.entities.Animal;
import com.godlike.entities.AnimalState;
import com.godlike.entities.AnimalType;
import com.godlike.entities.Villager;
import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.FastMath;
import com.jme3.math.Quaternion;
import com.jme3.math.Vector3f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Box;
import com.jme3.scene.shape.Sphere;

import java.util.HashMap;
import java.util.Map;

/**
 * Renders animals as simple low-poly characters with walk bob animation.
 *
 * Each animal species has a distinctive shape and colour:
 *   PIG      — squat pink body, round snout, curly tail
 *   SHEEP    — fluffy white body (larger), black face + legs
 *   COW      — large black-and-white body, horns
 *   CHICKEN  — small yellow body, red comb, tiny wings
 */
public class AnimalRenderer {

    private static final float WANDER_FOOT = 0.18f; // distance from origin to feet bottom

    private final AssetManager    assetManager;
    private final Node             sceneNode;
    private final TerrainRenderer  terrainRenderer;
    private final WorldMap         world;

    /** Walk animation clock per animal [time]. */
    private final Map<Animal, float[]> walkTimerMap = new HashMap<>();

    public AnimalRenderer(AssetManager assetManager, Node sceneNode,
                          TerrainRenderer terrainRenderer, WorldMap world) {
        this.assetManager   = assetManager;
        this.sceneNode      = sceneNode;
        this.terrainRenderer = terrainRenderer;
        this.world           = world;
    }

    // ── Public API ────────────────────────────────────────────────────────────

    public void attach(Animal a) {
        Node node = buildNode(a);
        a.setSceneNode(node);
        sceneNode.attachChild(node);
        walkTimerMap.put(a, new float[]{0f});
    }

    public void detach(Animal a) {
        if (a.getSceneNode() != null) a.getSceneNode().removeFromParent();
        walkTimerMap.remove(a);
        legBaseYMap.remove(a);
    }

    public void update(Animal a, float tpf) {
        Node node = a.getSceneNode();
        if (node == null) return;

        AnimalState state = a.getState();

        if (state == AnimalState.BEING_CARRIED) {
            // Positioned above carrier's head by the carrier's scene node offset
            Villager carrier = a.getAttachedVillager();
            if (carrier == null || carrier.getSceneNode() == null) {
                node.setCullHint(Spatial.CullHint.Always);
                return;
            }
            node.setCullHint(Spatial.CullHint.Dynamic);
            // Sit on top of carrier's head (in world space)
            float mapHalf = world.getSize() / 2f;
            float wx = carrier.getPosX() - mapHalf;
            float wz = carrier.getPosZ() - mapHalf;
            float wy = terrainRenderer.getHeightAt(wx, wz) + 1.4f;
            node.setLocalTranslation(wx, wy, wz);
            node.setLocalRotation(Quaternion.IDENTITY);
            return;
        }

        if (state == AnimalState.BEING_DRAGGED) {
            Villager dragger = a.getAttachedVillager();
            if (dragger == null || dragger.getSceneNode() == null) {
                node.setCullHint(Spatial.CullHint.Always);
                return;
            }
            node.setCullHint(Spatial.CullHint.Dynamic);
            // Lie on ground behind the dragger
            float mapHalf = world.getSize() / 2f;
            float wx = dragger.getPosX() - mapHalf;
            float wz = dragger.getPosZ() - mapHalf;
            float wy = terrainRenderer.getHeightAt(wx, wz);
            // Offset half a unit behind the dragger using their facing direction
            float trailX = -dragger.getDirX();
            float trailZ = -dragger.getDirZ();
            float mag = (float) Math.sqrt(trailX * trailX + trailZ * trailZ);
            if (mag > 0) { trailX /= mag; trailZ /= mag; }
            node.setLocalTranslation(wx + trailX * 0.7f, wy + 0.05f, wz + trailZ * 0.7f);
            // Lie flat — rotate 90° forward around X
            node.setLocalRotation(new Quaternion().fromAngleAxis(-FastMath.HALF_PI, Vector3f.UNIT_X));
            return;
        }

        // Position on terrain
        float mapHalf = world.getSize() / 2f;
        float wx = a.getPosX() - mapHalf;
        float wz = a.getPosZ() - mapHalf;
        float wy = terrainRenderer.getHeightAt(wx, wz);
        if (wy < 0) wy = 0;

        // Walk bob
        float[] wt = walkTimerMap.computeIfAbsent(a, k -> new float[]{0f});
        boolean moving = (state == AnimalState.WANDERING || state == AnimalState.FLEEING
                || state == AnimalState.IN_FARM);
        if (moving) wt[0] += tpf;

        float bob  = moving ? FastMath.sin(wt[0] * 6f) * 0.03f : 0f;
        node.setLocalTranslation(wx, wy + WANDER_FOOT + bob, wz);

        // Face direction of movement
        float dx = a.getDirX(), dz = a.getDirZ();
        if (dx * dx + dz * dz > 0.01f) {
            float angle = FastMath.atan2(dx, dz);
            node.setLocalRotation(new Quaternion().fromAngleAxis(angle, Vector3f.UNIT_Y));
        }

        // Leg animation — alternate front/back pair
        animateLegs(a, node, moving, wt[0]);
    }

    // ── Node builders ─────────────────────────────────────────────────────────

    private Node buildNode(Animal a) {
        Node node = new Node("animal_" + a.getId());
        switch (a.getType()) {
            case PIG     -> buildPig(node);
            case SHEEP   -> buildSheep(node);
            case COW     -> buildCow(node);
            case CHICKEN -> buildChicken(node);
        }
        return node;
    }

    private void buildPig(Node n) {
        ColorRGBA pink = new ColorRGBA(0.95f, 0.70f, 0.72f, 1f);
        ColorRGBA snout = new ColorRGBA(0.88f, 0.58f, 0.60f, 1f);
        ColorRGBA dark  = new ColorRGBA(0.72f, 0.46f, 0.48f, 1f);
        // Body
        n.attachChild(geo("body", new Box(0.22f, 0.14f, 0.28f), pink));
        // Head
        Geometry head = geo("head", new Sphere(8, 8, 0.12f), pink);
        head.setLocalTranslation(0f, 0.04f, 0.30f);
        n.attachChild(head);
        // Snout
        Geometry snoutG = geo("snout", new Box(0.07f, 0.055f, 0.04f), snout);
        snoutG.setLocalTranslation(0f, 0.02f, 0.42f);
        n.attachChild(snoutG);
        // Legs (4 nubs) — named for animation
        for (int i = 0; i < 4; i++) {
            float lx = (i % 2 == 0) ? -0.12f : 0.12f;
            float lz = (i < 2) ? 0.16f : -0.14f;
            Geometry leg = geo("leg" + i, new Box(0.055f, 0.09f, 0.055f), dark);
            leg.setLocalTranslation(lx, -0.18f, lz);
            n.attachChild(leg);
        }
        // Curly tail — small sphere behind
        Geometry tail = geo("tail", new Sphere(4, 4, 0.04f), pink);
        tail.setLocalTranslation(0f, 0.06f, -0.30f);
        n.attachChild(tail);
    }

    private void buildSheep(Node n) {
        ColorRGBA wool  = new ColorRGBA(0.92f, 0.92f, 0.88f, 1f);
        ColorRGBA face  = new ColorRGBA(0.22f, 0.20f, 0.20f, 1f);
        // Fluffy body (larger box, slightly uneven)
        n.attachChild(geo("body", new Box(0.22f, 0.20f, 0.30f), wool));
        // Head
        Geometry head = geo("head", new Sphere(8, 8, 0.12f), face);
        head.setLocalTranslation(0f, 0.12f, 0.32f);
        n.attachChild(head);
        // Wool cap on head
        Geometry cap = geo("cap", new Box(0.10f, 0.08f, 0.08f), wool);
        cap.setLocalTranslation(0f, 0.22f, 0.32f);
        n.attachChild(cap);
        // Legs
        for (int i = 0; i < 4; i++) {
            float lx = (i % 2 == 0) ? -0.12f : 0.12f;
            float lz = (i < 2) ? 0.18f : -0.16f;
            Geometry leg = geo("leg" + i, new Box(0.055f, 0.10f, 0.055f), face);
            leg.setLocalTranslation(lx, -0.22f, lz);
            n.attachChild(leg);
        }
    }

    private void buildCow(Node n) {
        ColorRGBA white  = new ColorRGBA(0.92f, 0.90f, 0.85f, 1f);
        ColorRGBA black  = new ColorRGBA(0.15f, 0.13f, 0.13f, 1f);
        // Body
        n.attachChild(geo("body", new Box(0.26f, 0.20f, 0.38f), white));
        // Black patch on back
        Geometry patch = geo("patch", new Box(0.14f, 0.05f, 0.12f), black);
        patch.setLocalTranslation(0.06f, 0.22f, 0.05f);
        n.attachChild(patch);
        // Head
        Geometry head = geo("head", new Box(0.14f, 0.13f, 0.16f), white);
        head.setLocalTranslation(0f, 0.10f, 0.50f);
        n.attachChild(head);
        // Horns
        Geometry hornL = geo("hornL", new Box(0.02f, 0.06f, 0.02f), new ColorRGBA(0.85f,0.78f,0.50f,1f));
        hornL.setLocalTranslation(-0.12f, 0.24f, 0.50f);
        n.attachChild(hornL);
        Geometry hornR = geo("hornR", new Box(0.02f, 0.06f, 0.02f), new ColorRGBA(0.85f,0.78f,0.50f,1f));
        hornR.setLocalTranslation(0.12f, 0.24f, 0.50f);
        n.attachChild(hornR);
        // Legs
        for (int i = 0; i < 4; i++) {
            float lx = (i % 2 == 0) ? -0.16f : 0.16f;
            float lz = (i < 2) ? 0.24f : -0.20f;
            Geometry leg = geo("leg" + i, new Box(0.07f, 0.14f, 0.07f), black);
            leg.setLocalTranslation(lx, -0.26f, lz);
            n.attachChild(leg);
        }
    }

    private void buildChicken(Node n) {
        ColorRGBA body  = new ColorRGBA(0.96f, 0.88f, 0.28f, 1f); // yellow
        ColorRGBA red   = new ColorRGBA(0.88f, 0.18f, 0.10f, 1f);
        ColorRGBA beak  = new ColorRGBA(0.95f, 0.65f, 0.10f, 1f);
        // Body
        n.attachChild(geo("body", new Box(0.12f, 0.12f, 0.16f), body));
        // Head
        Geometry head = geo("head", new Sphere(6, 6, 0.09f), body);
        head.setLocalTranslation(0f, 0.10f, 0.18f);
        n.attachChild(head);
        // Comb
        Geometry comb = geo("comb", new Box(0.02f, 0.04f, 0.03f), red);
        comb.setLocalTranslation(0f, 0.22f, 0.18f);
        n.attachChild(comb);
        // Beak
        Geometry bk = geo("beak", new Box(0.03f, 0.02f, 0.04f), beak);
        bk.setLocalTranslation(0f, 0.10f, 0.27f);
        n.attachChild(bk);
        // Tiny wings
        Geometry wingL = geo("wingL", new Box(0.06f, 0.06f, 0.10f), body);
        wingL.setLocalTranslation(-0.17f, 0.02f, 0f);
        n.attachChild(wingL);
        Geometry wingR = geo("wingR", new Box(0.06f, 0.06f, 0.10f), body);
        wingR.setLocalTranslation(0.17f, 0.02f, 0f);
        n.attachChild(wingR);
        // Legs (very short)
        Geometry legL = geo("leg0", new Box(0.03f, 0.05f, 0.03f), beak);
        legL.setLocalTranslation(-0.06f, -0.14f, 0.02f);
        n.attachChild(legL);
        Geometry legR = geo("leg1", new Box(0.03f, 0.05f, 0.03f), beak);
        legR.setLocalTranslation(0.06f, -0.14f, 0.02f);
        n.attachChild(legR);
    }

    // ── Leg animation ─────────────────────────────────────────────────────────

    /** Per-animal base leg Y positions (initial Y when attached). */
    private final Map<Animal, float[]> legBaseYMap = new HashMap<>();

    private void animateLegs(Animal a, Node node, boolean moving, float wt) {
        if (!moving) return;
        // Cache initial leg Y values on first call
        float[] baseY = legBaseYMap.computeIfAbsent(a, k -> {
            float[] ys = new float[4];
            for (int i = 0; i < 4; i++) {
                Spatial leg = node.getChild("leg" + i);
                ys[i] = (leg != null) ? leg.getLocalTranslation().y : -0.18f;
            }
            return ys;
        });

        float swing = FastMath.sin(wt * 5f) * 0.05f;
        for (int i = 0; i < 4; i++) {
            Spatial leg = node.getChild("leg" + i);
            if (leg == null) continue;
            float phase = (i < 2) ? swing : -swing;
            leg.setLocalTranslation(
                    leg.getLocalTranslation().x,
                    baseY[i] + phase,
                    leg.getLocalTranslation().z);
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private Geometry geo(String name, com.jme3.scene.Mesh mesh, ColorRGBA color) {
        Geometry g = new Geometry(name, mesh);
        g.setMaterial(mat(color));
        return g;
    }

    private Material mat(ColorRGBA color) {
        Material m = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        m.setColor("Color", color);
        return m;
    }
}
