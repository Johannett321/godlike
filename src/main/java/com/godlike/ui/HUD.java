package com.godlike.ui;

import com.godlike.entities.Villager;
import com.godlike.input.BuildingPlacer;
import com.godlike.input.ToolMode;
import com.godlike.systems.HappinessSystem;
import com.godlike.systems.ResourceSystem;
import com.godlike.systems.ScoreSystem;
import com.godlike.world.WorldMap;
import com.jme3.font.BitmapFont;
import com.jme3.font.BitmapText;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector2f;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Node;
import com.jme3.scene.Geometry;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Quad;
import com.jme3.asset.AssetManager;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.renderer.Camera;

import java.util.function.Supplier;

/**
 * Screen-space HUD using JME's built-in BitmapText and Geometry UI elements.
 * No external GUI library required.
 *
 * Bottom toolbar: Raise | Lower | Demolish | Build (opens BuildMenu)
 */
public class HUD {

    private final AssetManager assetManager;
    private final Node guiNode;
    private final Camera cam;

    private final WorldMap world;
    private final ResourceSystem resources;
    private final ScoreSystem score;
    private final HappinessSystem happiness;
    private BuildingPlacer placer;
    private Supplier<ToolMode> toolSupplier;

    // Text labels
    private BitmapText scoreText;
    private BitmapText resourceText;
    private BitmapText populationText;
    private BitmapText happinessText;
    private BitmapText statusText;

    // Toolbar — 3 tools + 1 build toggle
    private static final int NUM_BTNS = 4;
    private final ToolButton[] toolButtons = new ToolButton[NUM_BTNS];

    // Build button bounds for click detection [x,y,w,h]
    private float[] buildBtnBounds;

    private String statusMessage = "";

    // Villager profile panel
    private Villager selectedVillager;
    private Node profilePanel;
    private BitmapText profileText;

    // Build menu
    private BuildMenu buildMenu;

    public HUD(AssetManager assetManager, Node guiNode, Camera cam,
               WorldMap world, ResourceSystem resources,
               ScoreSystem score, HappinessSystem happiness) {
        this.assetManager = assetManager;
        this.guiNode = guiNode;
        this.cam = cam;
        this.world = world;
        this.resources = resources;
        this.score = score;
        this.happiness = happiness;
        build();
    }

    public void setPlacer(BuildingPlacer placer) { this.placer = placer; }
    public void setToolSupplier(Supplier<ToolMode> s) { this.toolSupplier = s; }
    public void setBuildMenu(BuildMenu menu) { this.buildMenu = menu; }
    public BuildMenu getBuildMenu() { return buildMenu; }

    private void build() {
        BitmapFont font = assetManager.loadFont("Interface/Fonts/Default.fnt");

        int sw = cam.getWidth();
        int sh = cam.getHeight();

        // ── Top-left: Score & happiness ───────────────────────────────────────
        scoreText      = label(font, "", sw * 0.01f, sh - 28f, ColorRGBA.Yellow);
        populationText = label(font, "", sw * 0.01f, sh - 56f, ColorRGBA.White);
        happinessText  = label(font, "", sw * 0.01f, sh - 84f, new ColorRGBA(0.5f, 1f, 0.5f, 1f));

        // ── Top-right: Resources ──────────────────────────────────────────────
        resourceText = label(font, "", sw * 0.65f, sh - 28f, ColorRGBA.White);

        // ── Bottom-center: status hint ────────────────────────────────────────
        statusText = label(font, "", sw * 0.20f, 62f, ColorRGBA.Orange);

        // ── Toolbar (bottom centre) ───────────────────────────────────────────
        float btnW = 130f, btnH = 46f, gap = 6f;
        float totalW = NUM_BTNS * btnW + (NUM_BTNS - 1) * gap;
        float startX = (sw - totalW) / 2f;
        float btnY = 10f;

        record TB(ToolMode mode, String label) {}
        TB[] defs = {
            new TB(ToolMode.TERRAIN_RAISE, "Raise [R]"),
            new TB(ToolMode.TERRAIN_LOWER, "Lower [L]"),
            new TB(ToolMode.DEMOLISH,      "Demolish [X]"),
            new TB(ToolMode.NONE,          "Build [B]"),   // special — opens menu
        };

        ColorRGBA[] btnColors = {
            new ColorRGBA(0.55f, 0.38f, 0.10f, 0.85f), // raise — earthy brown
            new ColorRGBA(0.30f, 0.20f, 0.08f, 0.85f), // lower — dark brown
            new ColorRGBA(0.55f, 0.10f, 0.10f, 0.85f), // demolish — red
            new ColorRGBA(0.15f, 0.35f, 0.55f, 0.85f), // build — sapphire blue
        };

        for (int i = 0; i < NUM_BTNS; i++) {
            float bx = startX + i * (btnW + gap);
            toolButtons[i] = new ToolButton(assetManager, guiNode, font,
                defs[i].mode(), defs[i].label(),
                bx, btnY, btnW, btnH, btnColors[i]);
            if (i == NUM_BTNS - 1) {
                // Remember build button bounds for click detection
                buildBtnBounds = new float[]{bx, btnY, btnW, btnH};
            }
        }

        buildProfilePanel(font, sw, sh);
    }

    private void buildProfilePanel(BitmapFont font, int sw, int sh) {
        float panelW = 250f, panelH = 190f;
        float px = sw - panelW - 12f, py = sh - 60f;

        Quad borderQuad = new Quad(panelW + 4f, panelH + 4f);
        Geometry border = new Geometry("profileBorder", borderQuad);
        Material borderMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        borderMat.setColor("Color", new ColorRGBA(0.60f, 0.45f, 0.15f, 0.92f));
        borderMat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
        border.setMaterial(borderMat);
        border.setQueueBucket(RenderQueue.Bucket.Gui);
        border.setLocalTranslation(px - 2f, py - panelH - 4f, 0f);

        Quad quad = new Quad(panelW, panelH);
        Geometry bg = new Geometry("profileBg", quad);
        Material bgMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        bgMat.setColor("Color", new ColorRGBA(0.08f, 0.06f, 0.14f, 0.92f));
        bgMat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
        bg.setMaterial(bgMat);
        bg.setQueueBucket(RenderQueue.Bucket.Gui);
        bg.setLocalTranslation(px, py - panelH, 1f);

        Quad titleQuad = new Quad(panelW, 28f);
        Geometry titleBar = new Geometry("profileTitle", titleQuad);
        Material titleMat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        titleMat.setColor("Color", new ColorRGBA(0.48f, 0.34f, 0.10f, 0.95f));
        titleMat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
        titleBar.setMaterial(titleMat);
        titleBar.setQueueBucket(RenderQueue.Bucket.Gui);
        titleBar.setLocalTranslation(px, py - 28f, 2f);

        profileText = new BitmapText(font, false);
        profileText.setSize(font.getCharSet().getRenderedSize() * 0.82f);
        profileText.setColor(new ColorRGBA(0.95f, 0.90f, 0.75f, 1f));
        profileText.setText("");
        profileText.setLocalTranslation(px + 12f, py - 8f, 3f);

        profilePanel = new Node("profilePanel");
        profilePanel.attachChild(border);
        profilePanel.attachChild(bg);
        profilePanel.attachChild(titleBar);
        profilePanel.attachChild(profileText);
        profilePanel.setCullHint(Spatial.CullHint.Always);
        guiNode.attachChild(profilePanel);
    }

    // ── Per-frame update ──────────────────────────────────────────────────────

    public void update(float tpf) {
        int pop = world.getVillagers().size();
        float avg = happiness.averageHappiness(world);

        scoreText.setText("Score: " + score.getScore() + " \u2605");
        populationText.setText("Population: " + pop);
        happinessText.setText(String.format("Happiness: %.0f%%", avg));
        resourceText.setText(String.format("Wood: %d   Stone: %d   Food: %d",
                resources.getWood(), resources.getStone(), resources.getFood()));

        updateProfilePanel();

        // Build menu hover
        if (buildMenu != null) {
            // pass cursor in JME screen space
        }

        // Highlight active tool button; highlight Build button when menu is open
        if (toolSupplier != null) {
            ToolMode active = toolSupplier.get();
            boolean menuOpen = buildMenu != null && buildMenu.isOpen();
            for (int i = 0; i < NUM_BTNS; i++) {
                ToolButton btn = toolButtons[i];
                if (i == NUM_BTNS - 1) {
                    // Build button — active when menu open OR a BUILD_* tool is selected
                    boolean buildActive = menuOpen
                        || active == ToolMode.BUILD_HOUSE
                        || active == ToolMode.BUILD_FARM
                        || active == ToolMode.BUILD_STONECUTTER
                        || active == ToolMode.BUILD_CARPENTER;
                    btn.setActive(buildActive);
                } else {
                    btn.setActive(btn.mode == active);
                }
            }
        }
    }

    public void setStatus(String msg) {
        statusMessage = msg;
        statusText.setText(msg);
    }

    // ── Build button click detection ──────────────────────────────────────────

    /**
     * Call on left-click. Returns true if the Build button was hit (caller should toggle menu).
     */
    public boolean isBuildButtonClick(Vector2f cursor) {
        if (buildBtnBounds == null) return false;
        float x = buildBtnBounds[0], y = buildBtnBounds[1],
              w = buildBtnBounds[2], h = buildBtnBounds[3];
        return cursor.x >= x && cursor.x <= x + w
            && cursor.y >= y && cursor.y <= y + h;
    }

    // ── Villager profile ──────────────────────────────────────────────────────

    public void showVillagerProfile(Villager v) {
        selectedVillager = v;
        profilePanel.setCullHint(Spatial.CullHint.Dynamic);
    }

    public void hideVillagerProfile() {
        selectedVillager = null;
        profilePanel.setCullHint(Spatial.CullHint.Always);
    }

    public boolean hasSelectedVillager() { return selectedVillager != null; }
    public Villager getSelectedVillager() { return selectedVillager; }

    private void updateProfilePanel() {
        if (selectedVillager == null) return;
        Villager v = selectedVillager;

        String job = switch (v.getJob()) {
            case NONE          -> "Unemployed";
            case FARMER        -> "Farmer";
            case STONECUTTER   -> "Stonecutter";
            case WOODCUTTER    -> "Woodcutter";
            case CARPENTER     -> "Carpenter";
            case HUNTER        -> "Hunter";
            case ANIMAL_FARMER -> "Animal Farmer";
            case FISHER        -> "Fisher";
        };
        String state = switch (v.getState()) {
            case IDLE        -> "Wandering";
            case WALKING     -> "Walking";
            case WORKING     -> "Working";
            case SLEEPING    -> "Sleeping";
            case SOCIALIZING -> "Socializing";
            case GATHERING   -> "Chopping wood";
            case BUILDING    -> "Constructing";
            case AIMING      -> "Aiming bow";
            case DRAGGING    -> "Dragging prey";
            case CHASING     -> "Chasing animal";
            case BELLY_FLOP  -> "Belly flopped!";
            case CARRYING    -> "Carrying animal";
            case MINING      -> "Mining in dungeon";
            case EATING      -> "Eating";
            case FISHING     -> "Fishing";
        };
        String home = v.getHome() != null ? "Yes" : "No home";
        String age  = v.getAgeStage().name().charAt(0)
                    + v.getAgeStage().name().substring(1).toLowerCase();

        String hunger = v.getAgeStage() == com.godlike.entities.AgeStage.CHILD
                ? "N/A" : String.format("%.0f%%", v.getHunger());
        profileText.setText(
            "  \u25b6 " + v.getName() + "\n" +
            "\n" +
            "  " + age + "  \u00b7  " + job + "\n" +
            "  Happiness:  " + String.format("%.0f%%", v.getHappiness()) + "\n" +
            "  Hunger:  " + hunger + "\n" +
            "  Home:  " + home + "\n" +
            "  State:  " + state
        );
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private BitmapText label(BitmapFont font, String text, float x, float y, ColorRGBA color) {
        BitmapText t = new BitmapText(font, false);
        t.setSize(font.getCharSet().getRenderedSize() * 0.85f);
        t.setColor(color);
        t.setText(text);
        t.setLocalTranslation(x, y, 0);
        guiNode.attachChild(t);
        return t;
    }

    // ── Inner: Tool button ────────────────────────────────────────────────────

    static class ToolButton {
        final ToolMode mode;
        final Material bgMat;
        final ColorRGBA baseColor;
        final BitmapText text;

        static final ColorRGBA ACTIVE_TINT = new ColorRGBA(1f, 0.85f, 0.1f, 1f);

        ToolButton(AssetManager am, Node guiNode, BitmapFont font,
                   ToolMode mode, String label,
                   float x, float y, float w, float h,
                   ColorRGBA color) {
            this.mode = mode;
            this.baseColor = color.clone();

            Quad quad = new Quad(w, h);
            Geometry bg = new Geometry("toolbtn_" + mode.name(), quad);
            bgMat = new Material(am, "Common/MatDefs/Misc/Unshaded.j3md");
            bgMat.setColor("Color", color);
            bgMat.getAdditionalRenderState().setBlendMode(
                com.jme3.material.RenderState.BlendMode.Alpha);
            bg.setMaterial(bgMat);
            bg.setLocalTranslation(x, y, 0);
            bg.setQueueBucket(RenderQueue.Bucket.Gui);
            guiNode.attachChild(bg);

            text = new BitmapText(font, false);
            text.setSize(font.getCharSet().getRenderedSize() * 0.78f);
            text.setColor(ColorRGBA.White);
            text.setText(label);
            text.setLocalTranslation(x + 6f, y + h - 5f, 1f);
            guiNode.attachChild(text);
        }

        void setActive(boolean active) {
            if (active) {
                bgMat.setColor("Color", ACTIVE_TINT);
                text.setColor(ColorRGBA.Black);
            } else {
                bgMat.setColor("Color", baseColor);
                text.setColor(ColorRGBA.White);
            }
        }
    }
}
