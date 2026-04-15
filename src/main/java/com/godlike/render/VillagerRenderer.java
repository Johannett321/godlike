package com.godlike.render;

import com.godlike.entities.AgeStage;
import com.godlike.entities.Job;
import com.godlike.entities.Villager;
import com.godlike.entities.VillagerState;
import com.jme3.math.Vector3f;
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
import java.util.function.Consumer;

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
    private Consumer<Villager> onFootstep;
    public void setOnFootstep(Consumer<Villager> cb) { this.onFootstep = cb; }

    /** Called when a hunter fires an arrow. */
    private Runnable onBowShot;
    public void setOnBowShot(Runnable cb) { this.onBowShot = cb; }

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
    /** Hammer geometry — attached to every villager, only shown during BUILDING state. */
    private final Map<Villager, Node> hammerMap = new HashMap<>();
    /** Running animation clock per villager (shared across animation states). */
    private final Map<Villager, float[]> buildAnimMap = new HashMap<>();
    /** Walk animation clock [timer, prevSign] per villager — sign change = footfall. */
    private final Map<Villager, float[]> walkAnimMap = new HashMap<>();

    /** Belly-flop animation: [0]=elapsed time, [1]=captured facing angle (radians). */
    private final Map<Villager, float[]> bellyFlopMap = new HashMap<>();

    // ── Arrow state per hunter (flying arrow geometry) ─────────────────────────
    // [geometry, startX, startY, startZ, targetX, targetY, targetZ, elapsed, duration, hit]
    private final Map<Villager, Object[]> arrowMap = new HashMap<>();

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

        // Build hammer — hidden until BUILDING state
        Node hammer = buildHammer();
        hammer.setCullHint(Spatial.CullHint.Always);
        node.attachChild(hammer);
        hammerMap.put(v, hammer);
    }

    public void detach(Villager v) {
        if (v.getSceneNode() != null) v.getSceneNode().removeFromParent();
        lastJobMap.remove(v);
        lastPos.remove(v);
        armMap.remove(v);
        legMap.remove(v);
        accessoryMap.remove(v);
        hammerMap.remove(v);
        buildAnimMap.remove(v);
        walkAnimMap.remove(v);
        bellyFlopMap.remove(v);
        // Remove any flying arrow
        Object[] arrow = arrowMap.remove(v);
        if (arrow != null) ((com.jme3.scene.Geometry) arrow[0]).removeFromParent();
    }

    public void update(Villager v, float tpf) {
        Node node = v.getSceneNode();
        if (node == null) return;

        // Hide sleeping or mining villagers (they're indoors / underground)
        if (v.getState() == VillagerState.SLEEPING || v.getState() == VillagerState.MINING) {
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

        // Belly flop: short hop → fast forward fall → slam belly-down
        if (v.getState() == VillagerState.BELLY_FLOP) {
            float[] bf = bellyFlopMap.get(v);
            if (bf == null) {
                float[] angles = node.getLocalRotation().toAngles(null);
                bf = new float[]{ 0f, angles[1] };
                bellyFlopMap.put(v, bf);
            }
            bf[0] += tpf;
            float bt = bf[0];
            float facingAngle = bf[1];

            float FALL_PHASE = 0.38f; // total time to go from upright to flat
            float LAND_Y     = 0.18f * scale;
            float STAND_Y    = FOOT_OFFSET * scale;

            Quaternion facing = new Quaternion().fromAngleAxis(facingAngle, Vector3f.UNIT_Y);
            if (bt < FALL_PHASE) {
                float nt = bt / FALL_PHASE; // 0 → 1
                // Small quick hop — peaks early then drops fast
                float arcY  = FastMath.sin(nt * FastMath.PI) * 0.28f;
                float baseY = STAND_Y + (LAND_Y - STAND_Y) * nt;
                node.setLocalTranslation(wx, wy + baseY + arcY, wz);
                // Rotation accelerates hard at the end (cubic ease-in = gravity pull)
                float tiltFraction = nt * nt * nt;
                Quaternion tilt = new Quaternion().fromAngleAxis(FastMath.HALF_PI * tiltFraction, Vector3f.UNIT_X);
                node.setLocalRotation(facing.mult(tilt));
            } else {
                // Slammed flat on belly
                node.setLocalTranslation(wx, wy + LAND_Y, wz);
                Quaternion tilt = new Quaternion().fromAngleAxis(FastMath.HALF_PI, Vector3f.UNIT_X);
                node.setLocalRotation(facing.mult(tilt));
            }
        } else {
            bellyFlopMap.remove(v);
            node.setLocalTranslation(wx, wy + FOOT_OFFSET * scale, wz);
            // Rotation: face the direction of movement
            float facingOverride = v.getFacingAngle();
            if (!Float.isNaN(facingOverride)) {
                node.setLocalRotation(new Quaternion().fromAngleAxis(facingOverride, Vector3f.UNIT_Y));
            } else {
                float[] prev = lastPos.get(v);
                if (prev != null) {
                    float dx = v.getPosX() - prev[0];
                    float dz = v.getPosZ() - prev[1];
                    if (dx * dx + dz * dz > 0.0001f) {
                        float angle = FastMath.atan2(dx, dz);
                        node.setLocalRotation(new Quaternion().fromAngleAxis(angle, Vector3f.UNIT_Y));
                    }
                }
            }
        }
        lastPos.put(v, new float[]{v.getPosX(), v.getPosZ()});

        // Handle pending arrow fire
        if (v.isArrowPending()) {
            spawnArrow(v, wx, wy + 0.5f, wz);
            v.consumeArrow();
            if (onBowShot != null) onBowShot.run();
        }
        updateArrow(v, tpf);

        // Arm + accessory animations
        Geometry[] arms = armMap.get(v);
        Geometry acc = accessoryMap.get(v);
        if (arms != null) {
            VillagerState state = v.getState();
            Job job = v.getJob();

            if (state == VillagerState.BUILDING) {
                // Show hammer, hide job accessory while building
                Node hammer = hammerMap.get(v);
                if (hammer != null) hammer.setCullHint(Spatial.CullHint.Dynamic);
                if (acc != null)    acc.setCullHint(Spatial.CullHint.Always);

                float[] timer = buildAnimMap.computeIfAbsent(v, k -> new float[]{0f});
                timer[0] += tpf;
                // Fast asymmetric swing: linger briefly at top, snap down hard
                // Negative X rotation = arm swings forward and down (toward viewer)
                float raw   = (FastMath.sin(timer[0] * 14f - FastMath.HALF_PI) + 1f) / 2f;
                float raise = (float) Math.pow(raw, 0.3f); // spend more time raised
                // -10° = arm forward/down at impact, -110° = arm raised overhead (in front)
                float angle = FastMath.DEG_TO_RAD * (-10f - raise * 100f);
                com.jme3.math.Quaternion rot = new com.jme3.math.Quaternion();
                rot.fromAngleAxis(angle, Vector3f.UNIT_X);
                arms[1].setLocalRotation(rot);
                arms[1].setLocalTranslation(0.40f, -0.07f, 0f);
                // Left arm stays at rest
                arms[0].setLocalRotation(com.jme3.math.Quaternion.IDENTITY);
                arms[0].setLocalTranslation(-0.40f, -0.07f, 0f);
                // Hammer follows arm rotation — positioned at end of arm (below pivot)
                if (hammer != null) {
                    hammer.setLocalRotation(rot);
                    hammer.setLocalTranslation(0.40f, -0.07f, 0f);
                }

            } else if (state == VillagerState.GATHERING && job == Job.CARPENTER) {
                // Asymmetric axe-chop: quick downswing (30% of cycle), slow backswing (70%)
                // Axe is in the right arm (arms[1]); left arm stays at rest
                float[] timer = buildAnimMap.computeIfAbsent(v, k -> new float[]{0f});
                timer[0] += tpf;
                float CYCLE = 0.80f;
                float phase = (timer[0] % CYCLE) / CYCLE; // 0..1 within one chop cycle
                float chop; // 0 = arm raised (top), 1 = arm at impact (low/forward)
                if (phase < 0.30f) {
                    // Quick downswing — ease-in (accelerates toward impact)
                    float t = phase / 0.30f; // 0→1
                    chop = t * t; // quadratic ease-in
                } else {
                    // Slow backswing — ease-out (decelerates on the way up)
                    float t = (phase - 0.30f) / 0.70f; // 0→1
                    chop = 1f - t * t; // quadratic ease-out back to raised position
                }
                // Right arm: raised overhead at chop=0, swung forward/down at chop=1
                // Use rotation: -120° = arm overhead (raised), -5° = arm forward/down (impact)
                float chopAngle = FastMath.DEG_TO_RAD * (-120f + chop * 115f);
                com.jme3.math.Quaternion chopRot = new com.jme3.math.Quaternion();
                chopRot.fromAngleAxis(chopAngle, Vector3f.UNIT_X);
                arms[1].setLocalRotation(chopRot);
                arms[1].setLocalTranslation(0.40f, -0.07f, 0f);
                // Left arm at rest
                arms[0].setLocalRotation(com.jme3.math.Quaternion.IDENTITY);
                arms[0].setLocalTranslation(-0.40f, -0.07f, 0f);
                // Axe accessory follows right arm rotation
                if (acc != null) {
                    acc.setLocalRotation(chopRot);
                    acc.setLocalTranslation(0.46f, -0.08f, 0f);
                }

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

            } else if (state == VillagerState.AIMING) {
                // Hunter draws bow: left arm holds bow forward, right arm draws string back
                float[] timer = buildAnimMap.computeIfAbsent(v, k -> new float[]{0f});
                timer[0] += tpf;
                float draw = FastMath.sin(timer[0] * 3f) * 0.03f; // subtle string tremble
                arms[0].setLocalTranslation(-0.40f, 0.10f, -0.24f + draw); // left arm forward (holding bow)
                arms[1].setLocalTranslation( 0.40f, 0.08f,  0.20f - draw); // right arm drawn back
                if (acc != null && job == Job.HUNTER) {
                    // Bow held vertically in front of hunter
                    acc.setLocalTranslation(-0.10f, 0.10f, -0.28f);
                }
                // Also move string to match bow
                Spatial bowString = node.getChild("bowString");
                if (bowString != null) bowString.setLocalTranslation(-0.10f, 0.10f, -0.32f);

            } else if (state == VillagerState.DRAGGING) {
                // Hunter drags; both arms hang low and slightly back
                float[] timer = walkAnimMap.computeIfAbsent(v, k -> new float[]{0f, 0f});
                float swingArm = FastMath.sin(timer[0] * WALK_HZ) * 0.08f;
                arms[0].setLocalTranslation(-0.40f, -0.18f, -swingArm + 0.10f);
                arms[1].setLocalTranslation( 0.40f, -0.18f,  swingArm + 0.10f);
                if (acc != null && job == Job.HUNTER) {
                    acc.setLocalTranslation(-0.46f, -0.18f, 0.10f);
                }

            } else if (state == VillagerState.CHASING) {
                // Exaggerated run: arms pump wildly
                float[] timer = walkAnimMap.computeIfAbsent(v, k -> new float[]{0f, 0f});
                float swingArm = FastMath.sin(timer[0] * WALK_HZ * 1.4f) * 0.28f;
                arms[0].setLocalTranslation(-0.40f, -0.07f + Math.abs(swingArm) * 0.3f, -swingArm);
                arms[1].setLocalTranslation( 0.40f, -0.07f + Math.abs(swingArm) * 0.3f,  swingArm);

            } else if (state == VillagerState.CARRYING) {
                // Arms raised above head, holding animal
                arms[0].setLocalTranslation(-0.40f, 0.30f, -0.05f);
                arms[1].setLocalTranslation( 0.40f, 0.30f, -0.05f);

            } else if (state == VillagerState.BELLY_FLOP) {
                float[] bf = bellyFlopMap.get(v);
                float bt = bf != null ? bf[0] : 0f;
                float FALL_PHASE = 0.38f;
                if (bt < FALL_PHASE) {
                    // Arms fling outward as body pitches forward
                    float nt = bt / FALL_PHASE;
                    float fling = nt * 0.22f;
                    arms[0].setLocalTranslation(-0.40f, -0.07f + fling, -0.10f - fling);
                    arms[1].setLocalTranslation( 0.40f, -0.07f + fling, -0.10f - fling);
                } else {
                    // Landed — arms splayed flat
                    arms[0].setLocalTranslation(-0.40f, -0.07f, 0.12f);
                    arms[1].setLocalTranslation( 0.40f, -0.07f, 0.12f);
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

            } else if (state == VillagerState.EATING) {
                // Sitting pose: arms bent forward as if holding food up to mouth
                float eatBob = FastMath.sin(tpf * 3.5f) * 0.02f; // gentle eating rhythm
                arms[0].setLocalTranslation(-0.40f, 0.08f + eatBob, -0.22f);
                arms[1].setLocalTranslation( 0.40f, 0.08f + eatBob, -0.22f);

            } else if (state == VillagerState.FISHING) {
                // Right arm extended forward and slightly down (holding rod), gentle sway
                float[] timer = buildAnimMap.computeIfAbsent(v, k -> new float[]{0f});
                timer[0] += tpf;
                float sway = FastMath.sin(timer[0] * 1.2f) * 0.025f; // gentle idle bob
                // Right arm: extended forward (rod-holding pose)
                arms[1].setLocalTranslation( 0.40f, -0.04f + sway, -0.20f);
                // Left arm: relaxed at side, slight corresponding sway
                arms[0].setLocalTranslation(-0.40f, -0.07f - sway * 0.5f, 0f);

            } else {
                buildAnimMap.remove(v);
                walkAnimMap.remove(v);
                // Reset arms to rest (translation + rotation)
                arms[0].setLocalRotation(com.jme3.math.Quaternion.IDENTITY);
                arms[1].setLocalRotation(com.jme3.math.Quaternion.IDENTITY);
                arms[0].setLocalTranslation(-0.40f, -0.07f, 0f);
                arms[1].setLocalTranslation( 0.40f, -0.07f, 0f);
                // Hide hammer, restore job accessory
                Node hammer = hammerMap.get(v);
                if (hammer != null) hammer.setCullHint(Spatial.CullHint.Always);
                if (acc != null) acc.setCullHint(Spatial.CullHint.Dynamic);
                if (acc != null) {
                    if (job == Job.CARPENTER)  acc.setLocalTranslation(-0.46f, -0.08f,  0f);
                    if (job == Job.FARMER)     acc.setLocalTranslation( 0.46f, -0.08f, 0.05f);
                    if (job == Job.HUNTER)     acc.setLocalTranslation(-0.44f, 0.04f, -0.10f);
                }
                if (job == Job.HUNTER) {
                    Spatial bowString = node.getChild("bowString");
                    if (bowString != null) bowString.setLocalTranslation(-0.44f, 0.04f, -0.14f);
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

            } else if (v.getState() == VillagerState.CHASING || v.getState() == VillagerState.DRAGGING
                    || v.getState() == VillagerState.CARRYING) {
                // Exaggerated or weighted walk cycle
                float hz = v.getState() == VillagerState.CHASING ? WALK_HZ * 1.4f : WALK_HZ * 0.85f;
                float amp = v.getState() == VillagerState.CHASING ? 0.24f : 0.14f;
                float[] wt = walkAnimMap.computeIfAbsent(v, k -> new float[]{0f, 0f});
                wt[0] += tpf;
                float swing = FastMath.sin(wt[0] * hz);
                float lLz =  swing * amp;
                float lRz = -swing * amp;
                legs[0].setLocalTranslation(-0.13f, -0.50f, lLz);
                legs[1].setLocalTranslation( 0.13f, -0.50f, lRz);
                legs[2].setLocalTranslation(-0.13f, -0.65f, 0.02f + lLz);
                legs[3].setLocalTranslation( 0.13f, -0.65f, 0.02f + lRz);

            } else if (v.getState() == VillagerState.WALKING) {
                float[] wt = walkAnimMap.computeIfAbsent(v, k -> new float[]{0f, 0f});
                wt[0] += tpf;

                float swing = FastMath.sin(wt[0] * WALK_HZ); // –1 to +1

                // Detect sign change → footfall
                float prevSign = wt[1];
                float curSign  = Math.signum(swing);
                if (prevSign != 0 && prevSign != curSign && onFootstep != null) {
                    onFootstep.accept(v);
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
            case HUNTER -> {
                // Bow: vertical limb
                ColorRGBA bowColor = new ColorRGBA(0.45f, 0.28f, 0.07f, 1f);
                Geometry bow = geo("accessory", new Box(0.04f, 0.26f, 0.03f), bowColor);
                bow.setLocalTranslation(-0.44f, 0.04f, -0.10f);
                node.attachChild(bow);
                // Bow string: thin vertical strip slightly in front of the limb
                Geometry string = geo("bowString", new Box(0.006f, 0.22f, 0.006f),
                        new ColorRGBA(0.85f, 0.82f, 0.70f, 1f));
                string.setLocalTranslation(-0.44f, 0.04f, -0.14f);
                node.attachChild(string);
            }
            case FISHER -> {
                // Fishing rod: thin long handle
                Geometry rod = geo("accessory", new Box(0.018f, 0.28f, 0.018f),
                        new ColorRGBA(0.38f, 0.22f, 0.06f, 1f));
                rod.setLocalTranslation(0.46f, -0.08f, -0.05f);
                node.attachChild(rod);
            }
            default -> {} // NONE, WOODCUTTER, ANIMAL_FARMER — no accessory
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
            case NONE          -> new ColorRGBA(0.72f, 0.65f, 0.55f, 1f); // beige
            case FARMER        -> new ColorRGBA(0.26f, 0.68f, 0.22f, 1f); // grass green
            case STONECUTTER   -> new ColorRGBA(0.60f, 0.60f, 0.65f, 1f); // stone gray
            case WOODCUTTER    -> new ColorRGBA(0.42f, 0.26f, 0.10f, 1f); // bark brown
            case CARPENTER     -> new ColorRGBA(0.82f, 0.50f, 0.14f, 1f); // amber orange
            case HUNTER        -> new ColorRGBA(0.36f, 0.48f, 0.22f, 1f); // forest green
            case ANIMAL_FARMER -> new ColorRGBA(0.55f, 0.40f, 0.70f, 1f); // soft purple
            case FISHER        -> new ColorRGBA(0.22f, 0.45f, 0.62f, 1f); // ocean blue
        };
    }

    private static ColorRGBA hatColor(Job job, boolean isChild) {
        if (isChild) return new ColorRGBA(1.00f, 0.65f, 0.08f, 1f); // orange child hat
        return switch (job) {
            case FARMER        -> new ColorRGBA(0.88f, 0.78f, 0.28f, 1f); // straw yellow
            case CARPENTER     -> new ColorRGBA(0.30f, 0.17f, 0.05f, 1f); // dark wood cap
            case STONECUTTER   -> new ColorRGBA(0.48f, 0.48f, 0.54f, 1f); // stone gray cap
            case WOODCUTTER    -> new ColorRGBA(0.38f, 0.20f, 0.07f, 1f); // bark cap
            case HUNTER        -> new ColorRGBA(0.22f, 0.32f, 0.12f, 1f); // dark green hood
            case ANIMAL_FARMER -> new ColorRGBA(0.42f, 0.28f, 0.55f, 1f); // purple cap
            case NONE          -> new ColorRGBA(0.54f, 0.46f, 0.34f, 1f); // plain cap
            case FISHER        -> new ColorRGBA(0.12f, 0.28f, 0.42f, 1f); // navy cap
        };
    }

    private static ColorRGBA darken(ColorRGBA c, float f) {
        return new ColorRGBA(c.r * f, c.g * f, c.b * f, 1f);
    }

    // ── Hammer geometry ───────────────────────────────────────────────────────

    /**
     * Builds a hammer Node: dark-brown handle + iron-grey head at the striking end.
     * The node pivot sits at the arm attachment point (same as armR's local origin),
     * so when we copy armR's rotation the hammer swings with it.
     * The handle extends downward (−Y) from the pivot, head at the bottom.
     */
    private Node buildHammer() {
        Node hammer = new Node("hammer");

        // Handle: thin vertical box; pivot is at top, tip is 0.35 below
        Geometry handle = geo("hammerHandle",
                new Box(0.030f, 0.175f, 0.030f),
                new ColorRGBA(0.36f, 0.20f, 0.06f, 1f)); // dark wood
        handle.setLocalTranslation(0f, -0.175f, 0f); // centre of box 0.175 below pivot
        hammer.attachChild(handle);

        // Head: wider flat box at the very bottom of the handle
        Geometry head = geo("hammerHead",
                new Box(0.090f, 0.055f, 0.055f),
                new ColorRGBA(0.50f, 0.50f, 0.55f, 1f)); // iron grey
        head.setLocalTranslation(0f, -0.385f, 0f); // just below handle end
        hammer.attachChild(head);

        return hammer;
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

    // ── Arrow ─────────────────────────────────────────────────────────────────

    private void spawnArrow(Villager v, float fromX, float fromY, float fromZ) {
        // Remove any existing arrow for this villager
        Object[] existing = arrowMap.remove(v);
        if (existing != null) ((com.jme3.scene.Geometry) existing[0]).removeFromParent();

        float mapHalf = world.getSize() / 2f;
        float targetX = v.getArrowTargetX() - mapHalf;
        float targetZ = v.getArrowTargetZ() - mapHalf;
        float targetY = terrainRenderer.getHeightAt(targetX, targetZ) + 0.4f;

        // Arrow geometry: thin box along Z axis
        com.jme3.scene.Geometry arrow = geo("arrow",
                new com.jme3.scene.shape.Box(0.02f, 0.02f, 0.25f),
                new ColorRGBA(0.72f, 0.55f, 0.18f, 1f));
        sceneNode.attachChild(arrow);

        // Point arrow toward target
        float dx = targetX - fromX;
        float dy = targetY - fromY;
        float dz = targetZ - fromZ;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len > 0.001f) {
            float yaw   = FastMath.atan2(dx, dz);
            float pitch = -FastMath.atan2(dy, (float) Math.sqrt(dx * dx + dz * dz));
            arrow.setLocalRotation(
                    new Quaternion().fromAngles(pitch, yaw, 0f));
        }
        arrow.setLocalTranslation(fromX, fromY, fromZ);

        float duration = v.isArrowHit() ? 0.4f : 0.6f; // hit = reaches animal; miss = flies past
        arrowMap.put(v, new Object[]{arrow, fromX, fromY, fromZ, targetX, targetY, targetZ,
                0f, duration, v.isArrowHit()});
    }

    private void updateArrow(Villager v, float tpf) {
        Object[] arrow = arrowMap.get(v);
        if (arrow == null) return;

        com.jme3.scene.Geometry geo = (com.jme3.scene.Geometry) arrow[0];
        float sx = (float) arrow[1], sy = (float) arrow[2], sz = (float) arrow[3];
        float tx = (float) arrow[4], ty = (float) arrow[5], tz = (float) arrow[6];
        float elapsed  = (float) arrow[7];
        float duration = (float) arrow[8];
        boolean hit    = (boolean) arrow[9];

        elapsed += tpf;
        arrow[7] = elapsed;

        if (elapsed > duration + 0.3f) {
            // Remove arrow
            geo.removeFromParent();
            arrowMap.remove(v);
            return;
        }

        if (elapsed <= duration) {
            float t = elapsed / duration;
            // Slight arc (parabola) for the arrow flight
            float arcY = hit ? FastMath.sin(t * FastMath.PI) * 0.3f : FastMath.sin(t * FastMath.PI) * 0.5f;
            float cx = sx + (tx - sx) * t;
            float cy = sy + (ty - sy) * t + arcY;
            float cz = sz + (tz - sz) * t;
            geo.setLocalTranslation(cx, cy, cz);
        }
        // After duration: arrow stays at target position briefly
    }
}
