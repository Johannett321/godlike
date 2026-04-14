package com.godlike.render;

import com.godlike.entities.AgeStage;
import com.godlike.entities.Job;
import com.godlike.entities.Villager;
import com.godlike.entities.VillagerState;
import com.godlike.world.WorldMap;
import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.math.ColorRGBA;
import com.jme3.math.FastMath;
import com.jme3.math.Quaternion;
import com.jme3.scene.Geometry;
import com.jme3.scene.Mesh;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Box;
import com.jme3.scene.shape.Sphere;

import java.util.HashMap;
import java.util.Map;

/**
 * Renders villagers as colourful low-poly characters.
 *
 * Body colour reflects the villager's job (or age for children).
 * Each adult has: body, legs, arms, head, eyes, job-specific hat.
 * Children are scaled down to 0.5× and use a bright yellow.
 */
public class VillagerRenderer {

    private static final ColorRGBA SKIN_COLOR = new ColorRGBA(0.96f, 0.80f, 0.65f, 1f);
    private static final ColorRGBA EYE_COLOR  = new ColorRGBA(0.08f, 0.06f, 0.04f, 1f);

    // Distance from node origin to the very bottom of the legs (local space)
    private static final float FOOT_OFFSET = 0.72f;

    private static final float WALK_HZ = 7.0f; // leg-swing angular frequency (rad/s)

    private final AssetManager assetManager;
    private final Node sceneNode;
    private final TerrainRenderer terrainRenderer;
    private final WorldMap world;

    /** Called each time a villager's foot hits the ground (sign-change detection). */
    private Runnable onFootstep;
    public void setOnFootstep(Runnable cb) { this.onFootstep = cb; }

    /** Last job seen per villager — used to detect job changes and refresh colours. */
    private final Map<Villager, Job> lastJobMap = new HashMap<>();
    /** Last tile position — used to compute facing direction. */
    private final Map<Villager, float[]> lastPos = new HashMap<>();
    /** Arm geometry references [armL, armR] per villager — for animations. */
    private final Map<Villager, Geometry[]> armMap = new HashMap<>();
    /** Leg+foot geometry references [legL, legR, footL, footR] per villager. */
    private final Map<Villager, Geometry[]> legMap = new HashMap<>();
    /** Job-tool accessory geometry per villager (hoe for farmer, axe for carpenter). */
    private final Map<Villager, Geometry> accessoryMap = new HashMap<>();
    /** Running animation clock per villager (shared across animation states). */
    private final Map<Villager, float[]> buildAnimMap = new HashMap<>();
    /** Walk animation clock [timer, prevSign] per villager — sign change = footfall. */
    private final Map<Villager, float[]> walkAnimMap = new HashMap<>();

    public VillagerRenderer(AssetManager assetManager, Node sceneNode,
                            TerrainRenderer terrainRenderer, WorldMap world) {
        this.assetManager    = assetManager;
        this.sceneNode       = sceneNode;
        this.terrainRenderer = terrainRenderer;
        this.world           = world;
    }

    // ── Public API ────────────────────────────────────────────────────────────

    public void attach(Villager v) {
        Node node = buildNode(v);
        v.setSceneNode(node);
        sceneNode.attachChild(node);
        lastJobMap.put(v, v.getJob());
        // Cache arm, leg, foot + accessory references for animation
        Geometry armL  = (Geometry) node.getChild("armL");
        Geometry armR  = (Geometry) node.getChild("armR");
        if (armL != null && armR != null) armMap.put(v, new Geometry[]{armL, armR});
        Geometry legL  = (Geometry) node.getChild("legL");
        Geometry legR  = (Geometry) node.getChild("legR");
        Geometry footL = (Geometry) node.getChild("footL");
        Geometry footR = (Geometry) node.getChild("footR");
        if (legL != null && legR != null && footL != null && footR != null)
            legMap.put(v, new Geometry[]{legL, legR, footL, footR});
        Geometry acc = (Geometry) node.getChild("accessory");
        if (acc != null) accessoryMap.put(v, acc);
    }

    public void detach(Villager v) {
        if (v.getSceneNode() != null) v.getSceneNode().removeFromParent();
        lastJobMap.remove(v);
        lastPos.remove(v);
        armMap.remove(v);
        legMap.remove(v);
        accessoryMap.remove(v);
        buildAnimMap.remove(v);
        walkAnimMap.remove(v);
    }

    public void update(Villager v, float tpf) {
        Node node = v.getSceneNode();
        if (node == null) return;

        // Hide sleeping villagers (they're indoors)
        if (v.getState() == VillagerState.SLEEPING) {
            node.setCullHint(Spatial.CullHint.Always);
            return;
        }
        node.setCullHint(Spatial.CullHint.Dynamic);

        // Position: raise so feet sit on terrain surface
        float mapHalf = world.getSize() / 2f;
        float wx = v.getPosX() - mapHalf;
        float wz = v.getPosZ() - mapHalf;
        float wy = terrainRenderer.getHeightAt(wx, wz);
        if (wy < 0) wy = 0;

        float scale = v.getAgeStage() == AgeStage.CHILD ? 0.50f : 1f;
        // When swimming, keep feet at water surface so villager doesn't sink below the plane
        if (v.isSwimming()) {
            float swimFloor = WaterRenderer.WATER_LEVEL - FOOT_OFFSET * scale;
            if (wy < swimFloor) wy = swimFloor;
        }
        node.setLocalScale(scale);
        node.setLocalTranslation(wx, wy + FOOT_OFFSET * scale, wz);

        // Rotation: face the direction of movement
        float[] prev = lastPos.get(v);
        if (prev != null) {
            float dx = v.getPosX() - prev[0];
            float dz = v.getPosZ() - prev[1];
            if (dx * dx + dz * dz > 0.0001f) {
                float angle = FastMath.atan2(dx, dz);
                node.setLocalRotation(new Quaternion().fromAngleAxis(angle, com.jme3.math.Vector3f.UNIT_Y));
            }
        }
        lastPos.put(v, new float[]{v.getPosX(), v.getPosZ()});

        // Arm + accessory animations
        Geometry[] arms = armMap.get(v);
        Geometry acc = accessoryMap.get(v);
        if (arms != null) {
            VillagerState state = v.getState();
            Job job = v.getJob();

            if (state == VillagerState.BUILDING) {
                // Hammer swing: right arm drives the nail, left follows lightly
                float[] timer = buildAnimMap.computeIfAbsent(v, k -> new float[]{0f});
                timer[0] += tpf;
                float swing = (FastMath.sin(timer[0] * 10f) + 1f) / 2f;
                arms[0].setLocalTranslation(-0.40f, -0.07f + (1f - swing) * 0.10f, -(1f - swing) * 0.09f);
                arms[1].setLocalTranslation( 0.40f, -0.07f + swing * 0.28f,  swing * 0.20f);

            } else if (state == VillagerState.GATHERING && job == Job.CARPENTER) {
                // Axe-chop: left arm (axe side) makes a big arc, right balances
                float[] timer = buildAnimMap.computeIfAbsent(v, k -> new float[]{0f});
                timer[0] += tpf;
                float chop = (FastMath.sin(timer[0] * 9f) + 1f) / 2f; // 0→1
                float armLdY =  chop * 0.36f;
                float armLdZ = -chop * 0.25f;
                arms[0].setLocalTranslation(-0.40f, -0.07f + armLdY, armLdZ);
                arms[1].setLocalTranslation( 0.40f, -0.07f + (1f - chop) * 0.10f, (1f - chop) * 0.08f);
                // Axe accessory follows left arm
                if (acc != null) acc.setLocalTranslation(-0.46f, -0.08f + armLdY, armLdZ);

            } else if (state == VillagerState.WORKING && job == Job.FARMER) {
                // Hoe rhythm: alternate arms in a slow digging push
                float[] timer = buildAnimMap.computeIfAbsent(v, k -> new float[]{0f});
                timer[0] += tpf;
                float dig = FastMath.sin(timer[0] * 5f); // –1 to +1
                float armRdY =  dig * 0.18f;
                float armRdZ = -dig * 0.14f;
                arms[0].setLocalTranslation(-0.40f, -0.07f - armRdY * 0.5f,  armRdZ * 0.5f);
                arms[1].setLocalTranslation( 0.40f, -0.07f + armRdY,         armRdZ);
                // Hoe accessory follows right arm
                if (acc != null) acc.setLocalTranslation(0.46f, -0.08f + armRdY, 0.05f + armRdZ);

            } else if (state == VillagerState.WALKING && v.isSwimming()) {
                // Breaststroke: both arms sweep forward then pull back together
                float[] wt = walkAnimMap.computeIfAbsent(v, k -> new float[]{0f, 0f});
                float stroke = (FastMath.sin(wt[0] * 2.2f) + 1f) / 2f; // 0→1 slow cycle
                float armZ   = -stroke * 0.28f;  // sweep forward (negative Z = forward)
                float armY   =  stroke * 0.12f;  // lift during extension
                arms[0].setLocalTranslation(-0.40f, -0.07f + armY, armZ);
                arms[1].setLocalTranslation( 0.40f, -0.07f + armY, armZ);
                if (acc != null) {
                    if (job == Job.CARPENTER) acc.setLocalTranslation(-0.46f, -0.08f + armY, armZ);
                    if (job == Job.FARMER)    acc.setLocalTranslation( 0.46f, -0.08f + armY, 0.05f + armZ);
                }

            } else if (state == VillagerState.WALKING) {
                // Arms counter-swing naturally while walking (opposite to legs)
                float[] timer = walkAnimMap.computeIfAbsent(v, k -> new float[]{0f, 0f});
                float swingArm = FastMath.sin(timer[0] * WALK_HZ) * 0.12f;
                arms[0].setLocalTranslation(-0.40f, -0.07f, -swingArm);
                arms[1].setLocalTranslation( 0.40f, -0.07f,  swingArm);
                if (acc != null) {
                    if (job == Job.CARPENTER) acc.setLocalTranslation(-0.46f, -0.08f, -swingArm);
                    if (job == Job.FARMER)    acc.setLocalTranslation( 0.46f, -0.08f, 0.05f + swingArm);
                }

            } else {
                buildAnimMap.remove(v);
                walkAnimMap.remove(v);
                // Reset arms to rest
                arms[0].setLocalTranslation(-0.40f, -0.07f, 0f);
                arms[1].setLocalTranslation( 0.40f, -0.07f, 0f);
                if (acc != null) {
                    if (job == Job.CARPENTER)  acc.setLocalTranslation(-0.46f, -0.08f,  0f);
                    if (job == Job.FARMER)     acc.setLocalTranslation( 0.46f, -0.08f, 0.05f);
                }
            }
        }

        // Leg + foot animation
        Geometry[] legs = legMap.get(v);
        if (legs != null) {
            if (v.getState() == VillagerState.WALKING && v.isSwimming()) {
                // Flutter kick: legs oscillate up/down (Y) out of phase
                float[] wt = walkAnimMap.computeIfAbsent(v, k -> new float[]{0f, 0f});
                wt[0] += tpf;
                float kick  = FastMath.sin(wt[0] * 4.5f);
                float lLy   = -0.44f + kick * 0.09f;
                float lRy   = -0.44f - kick * 0.09f;
                legs[0].setLocalTranslation(-0.13f, lLy, 0.06f);
                legs[1].setLocalTranslation( 0.13f, lRy, 0.06f);
                legs[2].setLocalTranslation(-0.13f, lLy - 0.13f, 0.10f);
                legs[3].setLocalTranslation( 0.13f, lRy - 0.13f, 0.10f);

            } else if (v.getState() == VillagerState.WALKING) {
                float[] wt = walkAnimMap.computeIfAbsent(v, k -> new float[]{0f, 0f});
                wt[0] += tpf;

                float swing = FastMath.sin(wt[0] * WALK_HZ); // –1 to +1

                // Detect sign change → footfall
                float prevSign = wt[1];
                float curSign  = Math.signum(swing);
                if (prevSign != 0 && prevSign != curSign && onFootstep != null) {
                    onFootstep.run();
                }
                wt[1] = curSign;

                float lLz =  swing * 0.16f;
                float lRz = -swing * 0.16f;
                float lLy = -0.50f + Math.max(0f, swing) * 0.06f;
                float lRy = -0.50f + Math.max(0f, -swing) * 0.06f;
                legs[0].setLocalTranslation(-0.13f, lLy, lLz);
                legs[1].setLocalTranslation( 0.13f, lRy, lRz);
                legs[2].setLocalTranslation(-0.13f, lLy - 0.15f, 0.02f + lLz);
                legs[3].setLocalTranslation( 0.13f, lRy - 0.15f, 0.02f + lRz);

            } else {
                legs[0].setLocalTranslation(-0.13f, -0.50f, 0f);
                legs[1].setLocalTranslation( 0.13f, -0.50f, 0f);
                legs[2].setLocalTranslation(-0.13f, -0.65f, 0.02f);
                legs[3].setLocalTranslation( 0.13f, -0.65f, 0.02f);
            }
        }

        // Refresh colours when job changes
        Job job = v.getJob();
        if (!job.equals(lastJobMap.get(v))) {
            lastJobMap.put(v, job);
            refreshColors(v);
        }
    }

    // ── Build node ────────────────────────────────────────────────────────────

    private Node buildNode(Villager v) {
        Node node = new Node("villager_" + v.getId());
        boolean isChild = v.getAgeStage() == AgeStage.CHILD;
        ColorRGBA bodyCol = bodyColor(v.getJob(), isChild);
        ColorRGBA legCol  = darken(bodyCol, 0.62f);

        // Body sphere
        Geometry body = geo("body", new Sphere(12, 12, 0.32f), bodyCol);
        node.attachChild(body);

        // Legs (two boxes below body)
        Geometry legL = geo("legL", new Box(0.095f, 0.22f, 0.095f), legCol);
        legL.setLocalTranslation(-0.13f, -0.50f, 0f);
        node.attachChild(legL);
        Geometry legR = geo("legR", new Box(0.095f, 0.22f, 0.095f), legCol);
        legR.setLocalTranslation(0.13f, -0.50f, 0f);
        node.attachChild(legR);

        // Feet (dark little boxes)
        ColorRGBA shoeCol = new ColorRGBA(0.18f, 0.12f, 0.06f, 1f);
        Geometry footL = geo("footL", new Box(0.11f, 0.07f, 0.14f), shoeCol);
        footL.setLocalTranslation(-0.13f, -0.72f + 0.07f, 0.02f);
        node.attachChild(footL);
        Geometry footR = geo("footR", new Box(0.11f, 0.07f, 0.14f), shoeCol);
        footR.setLocalTranslation(0.13f, -0.72f + 0.07f, 0.02f);
        node.attachChild(footR);

        // Arms
        Geometry armL = geo("armL", new Box(0.085f, 0.18f, 0.085f), bodyCol);
        armL.setLocalTranslation(-0.40f, -0.07f, 0f);
        node.attachChild(armL);
        Geometry armR = geo("armR", new Box(0.085f, 0.18f, 0.085f), bodyCol);
        armR.setLocalTranslation(0.40f, -0.07f, 0f);
        node.attachChild(armR);

        // Head
        Geometry head = geo("head", new Sphere(12, 12, 0.20f), SKIN_COLOR);
        head.setLocalTranslation(0, 0.46f, 0);
        node.attachChild(head);

        // Eyes (tiny dark boxes on front of head)
        Geometry eyeL = geo("eyeL", new Box(0.030f, 0.030f, 0.020f), EYE_COLOR);
        eyeL.setLocalTranslation(-0.09f, 0.50f, 0.18f);
        node.attachChild(eyeL);
        Geometry eyeR = geo("eyeR", new Box(0.030f, 0.030f, 0.020f), EYE_COLOR);
        eyeR.setLocalTranslation(0.09f, 0.50f, 0.18f);
        node.attachChild(eyeR);

        // Hat brim + crown (job-specific colour)
        ColorRGBA hatCol = hatColor(v.getJob(), isChild);
        Geometry brim = geo("hat_brim", new Box(0.27f, 0.030f, 0.27f), hatCol);
        brim.setLocalTranslation(0, 0.64f, 0);
        node.attachChild(brim);
        Geometry crown = geo("hat_crown", new Box(0.16f, 0.11f, 0.16f), hatCol);
        crown.setLocalTranslation(0, 0.775f, 0);
        node.attachChild(crown);

        // Job-specific accessory
        addJobAccessory(node, v.getJob(), isChild);

        return node;
    }

    /** Small visual detail that hints at the job (tool, sack, etc.). */
    private void addJobAccessory(Node node, Job job, boolean isChild) {
        if (isChild) return;
        switch (job) {
            case FARMER -> {
                // Tiny hoe handle
                Geometry hoe = geo("accessory", new Box(0.025f, 0.22f, 0.025f),
                        new ColorRGBA(0.50f, 0.30f, 0.08f, 1f));
                hoe.setLocalTranslation(0.46f, -0.08f, 0.05f);
                node.attachChild(hoe);
            }
            case CARPENTER -> {
                // Axe handle
                Geometry axe = geo("accessory", new Box(0.025f, 0.25f, 0.025f),
                        new ColorRGBA(0.35f, 0.20f, 0.06f, 1f));
                axe.setLocalTranslation(-0.46f, -0.08f, 0f);
                node.attachChild(axe);
            }
            case STONECUTTER -> {
                // Chisel
                Geometry chisel = geo("accessory", new Box(0.020f, 0.18f, 0.020f),
                        new ColorRGBA(0.65f, 0.65f, 0.70f, 1f));
                chisel.setLocalTranslation(0.46f, -0.06f, 0f);
                node.attachChild(chisel);
            }
            default -> {} // NONE, WOODCUTTER — no accessory
        }
    }

    // ── Colour refresh ────────────────────────────────────────────────────────

    private void refreshColors(Villager v) {
        Node node = v.getSceneNode();
        if (node == null) return;
        boolean isChild = v.getAgeStage() == AgeStage.CHILD;
        ColorRGBA bodyCol = bodyColor(v.getJob(), isChild);
        ColorRGBA legCol  = darken(bodyCol, 0.62f);
        ColorRGBA hatCol  = hatColor(v.getJob(), isChild);

        setColor(node, "body",      bodyCol);
        setColor(node, "armL",      bodyCol);
        setColor(node, "armR",      bodyCol);
        setColor(node, "legL",      legCol);
        setColor(node, "legR",      legCol);
        setColor(node, "hat_brim",  hatCol);
        setColor(node, "hat_crown", hatCol);
    }

    private void setColor(Node node, String name, ColorRGBA color) {
        Spatial child = node.getChild(name);
        if (child instanceof Geometry g) g.getMaterial().setColor("Color", color);
    }

    // ── Colour palettes ───────────────────────────────────────────────────────

    private static ColorRGBA bodyColor(Job job, boolean isChild) {
        if (isChild) return new ColorRGBA(1.00f, 0.88f, 0.18f, 1f); // bright yellow
        return switch (job) {
            case NONE        -> new ColorRGBA(0.72f, 0.65f, 0.55f, 1f); // beige
            case FARMER      -> new ColorRGBA(0.26f, 0.68f, 0.22f, 1f); // grass green
            case STONECUTTER -> new ColorRGBA(0.60f, 0.60f, 0.65f, 1f); // stone gray
            case WOODCUTTER  -> new ColorRGBA(0.42f, 0.26f, 0.10f, 1f); // bark brown
            case CARPENTER   -> new ColorRGBA(0.82f, 0.50f, 0.14f, 1f); // amber orange
        };
    }

    private static ColorRGBA hatColor(Job job, boolean isChild) {
        if (isChild) return new ColorRGBA(1.00f, 0.65f, 0.08f, 1f); // orange child hat
        return switch (job) {
            case FARMER      -> new ColorRGBA(0.88f, 0.78f, 0.28f, 1f); // straw yellow
            case CARPENTER   -> new ColorRGBA(0.30f, 0.17f, 0.05f, 1f); // dark wood cap
            case STONECUTTER -> new ColorRGBA(0.48f, 0.48f, 0.54f, 1f); // stone gray cap
            case WOODCUTTER  -> new ColorRGBA(0.38f, 0.20f, 0.07f, 1f); // bark cap
            case NONE        -> new ColorRGBA(0.54f, 0.46f, 0.34f, 1f); // plain cap
        };
    }

    private static ColorRGBA darken(ColorRGBA c, float f) {
        return new ColorRGBA(c.r * f, c.g * f, c.b * f, 1f);
    }

    // ── Mesh helpers ──────────────────────────────────────────────────────────

    private Geometry geo(String name, Mesh mesh, ColorRGBA color) {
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
