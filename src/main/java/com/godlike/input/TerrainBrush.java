package com.godlike.input;

import com.godlike.render.TerrainRenderer;
import com.godlike.systems.ScoreSystem;
import com.godlike.world.WorldMap;
import com.jme3.collision.CollisionResults;
import com.jme3.input.InputManager;
import com.jme3.input.MouseInput;
import com.jme3.input.controls.ActionListener;
import com.jme3.input.controls.MouseButtonTrigger;
import com.jme3.math.Ray;
import com.jme3.math.Vector2f;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;
import com.jme3.terrain.geomipmap.TerrainQuad;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Terrain raise/lower brush.
 * - Only active when ToolMode is TERRAIN_RAISE or TERRAIN_LOWER.
 * - Uses incremental TerrainQuad.setHeight() — no full mesh rebuild per frame.
 * - Ease-in: brush starts slow and ramps up to full speed after ~0.6s of holding.
 */
public class TerrainBrush implements ActionListener {

    /** Maximum height change per second at the brush centre (normalised 0-1 units). */
    private static final float MAX_STRENGTH  = 0.13f;
    private static final int   BRUSH_RADIUS  = 2;
    /** Seconds to reach full speed from a fresh press. */
    private static final float RAMP_DURATION = 0.6f;

    private final WorldMap world;
    private final TerrainRenderer terrainRenderer;
    private final Camera cam;
    private final InputManager input;
    private final Supplier<ToolMode> toolSupplier;
    private ScoreSystem scoreSystem;
    private Runnable onNoScore;

    /** Score cost per second while sculpting. */
    private static final float SCORE_COST_PER_SEC = 5f;
    private float scoreCostAccum = 0f;

    private boolean painting   = false;

    public boolean isPainting() { return painting; }
    private float   paintTimer = 0f;   // how long the button has been held this stroke

    public TerrainBrush(WorldMap world, TerrainRenderer terrainRenderer,
                        Camera cam, InputManager input,
                        Supplier<ToolMode> toolSupplier) {
        this.world = world;
        this.terrainRenderer = terrainRenderer;
        this.cam = cam;
        this.input = input;
        this.toolSupplier = toolSupplier;
        register();
    }

    public void setScoreSystem(ScoreSystem ss, Runnable onNoScore) {
        this.scoreSystem = ss;
        this.onNoScore = onNoScore;
    }

    private void register() {
        input.addMapping("BrushPaint", new MouseButtonTrigger(MouseInput.BUTTON_LEFT));
        input.addListener(this, "BrushPaint");
    }

    public void cleanup() {
        input.deleteMapping("BrushPaint");
    }

    @Override
    public void onAction(String name, boolean isPressed, float tpf) {
        ToolMode mode = toolSupplier.get();
        if (mode == ToolMode.TERRAIN_RAISE || mode == ToolMode.TERRAIN_LOWER) {
            if ("BrushPaint".equals(name)) {
                painting = isPressed;
                if (!isPressed) paintTimer = 0f; // reset ramp on release
            }
        } else {
            painting = false;
            paintTimer = 0f;
        }
    }

    public void update(float tpf) {
        ToolMode mode = toolSupplier.get();
        if (!painting || (mode != ToolMode.TERRAIN_RAISE && mode != ToolMode.TERRAIN_LOWER)) return;

        // Block sculpting if no score
        if (scoreSystem != null && scoreSystem.getScore() <= 0) {
            if (onNoScore != null) onNoScore.run();
            return;
        }

        // Advance the ramp timer while painting
        paintTimer = Math.min(paintTimer + tpf, RAMP_DURATION);

        // Smoothstep ramp: starts at 0, eases up to 1
        float t = paintTimer / RAMP_DURATION;
        float ramp = t * t * (3f - 2f * t); // smoothstep

        float frameStrength = MAX_STRENGTH * ramp * tpf;
        float sign = (mode == ToolMode.TERRAIN_RAISE) ? 1f : -1f;

        // Raycast
        Vector2f mousePos = input.getCursorPosition();
        Ray ray = new Ray(cam.getWorldCoordinates(mousePos, 0f),
                          cam.getWorldCoordinates(mousePos, 1f));
        ray.setDirection(ray.getDirection().subtract(ray.getOrigin()).normalizeLocal());

        TerrainQuad terrain = terrainRenderer.getTerrain();
        if (terrain == null) return;

        CollisionResults results = new CollisionResults();
        terrain.collideWith(ray, results);
        if (results.size() == 0) return;

        Vector3f contact = results.getClosestCollision().getContactPoint();
        int mapHalf = world.getSize() / 2;
        int centerX = Math.round(contact.x + mapHalf);
        int centerZ = Math.round(contact.z + mapHalf);

        // Collect affected tiles and update WorldMap + TerrainQuad in one pass
        List<Vector2f> xzList     = new ArrayList<>();
        List<Float>    heightList = new ArrayList<>();

        for (int dx = -BRUSH_RADIUS; dx <= BRUSH_RADIUS; dx++) {
            for (int dz = -BRUSH_RADIUS; dz <= BRUSH_RADIUS; dz++) {
                float dist = (float) Math.sqrt(dx * dx + dz * dz);
                if (dist > BRUSH_RADIUS) continue;

                // Smooth cosine falloff from centre
                float falloff = (float)(Math.cos(Math.PI * dist / BRUSH_RADIUS) * 0.5 + 0.5);

                int tx = centerX + dx;
                int tz = centerZ + dz;

                float newH = world.getHeight(tx, tz) + sign * frameStrength * falloff;
                world.setHeight(tx, tz, newH);

                // TerrainQuad expects world-space XZ and height in world units
                float worldX = tx - mapHalf;
                float worldZ = tz - mapHalf;
                xzList.add(new Vector2f(worldX, worldZ));
                heightList.add(world.getHeight(tx, tz) * TerrainRenderer.HEIGHT_SCALE);
            }
        }

        // Incremental update — no full mesh rebuild
        terrain.setHeight(xzList, heightList);
        terrain.updateModelBound();

        // Deduct score for sculpting
        if (scoreSystem != null && !xzList.isEmpty()) {
            scoreCostAccum += SCORE_COST_PER_SEC * tpf;
            if (scoreCostAccum >= 1f) {
                long deduct = (long) scoreCostAccum;
                scoreSystem.deductScore(deduct);
                scoreCostAccum -= deduct;
            }
        }
    }
}
