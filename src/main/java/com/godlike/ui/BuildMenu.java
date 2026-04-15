package com.godlike.ui;

import com.godlike.buildings.BuildingType;
import com.godlike.input.ToolMode;
import com.godlike.systems.ResourceSystem;
import com.godlike.systems.ScoreSystem;
import com.jme3.asset.AssetManager;
import com.jme3.font.BitmapFont;
import com.jme3.font.BitmapText;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector2f;
import com.jme3.renderer.Camera;
import com.jme3.renderer.queue.RenderQueue;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.Spatial;
import com.jme3.scene.shape.Quad;

import java.util.function.Consumer;

/**
 * Floating build menu opened by the Build button.
 * Shows all available buildings with their score cost and a short description.
 * Clicking a card selects that building type and closes the menu.
 */
public class BuildMenu {

    // Card dimensions
    private static final float PANEL_W   = 420f;
    private static final float CARD_H    = 76f;
    private static final float CARD_GAP  = 6f;
    private static final float HEADER_H  = 42f;
    private static final float PADDING   = 12f;

    private static final BuildingType[] TYPES = BuildingType.values();

    // Card colour swatches — matches building colour palettes
    private static final ColorRGBA[] CARD_COLORS = {
        new ColorRGBA(0.10f, 0.38f, 0.12f, 0.90f), // house  — forest green
        new ColorRGBA(0.40f, 0.28f, 0.06f, 0.90f), // farm   — wheat brown
        new ColorRGBA(0.38f, 0.38f, 0.40f, 0.90f), // cutter — stone grey
        new ColorRGBA(0.48f, 0.30f, 0.08f, 0.90f), // carpenter — pine amber
        new ColorRGBA(0.18f, 0.28f, 0.08f, 0.90f), // hunter hut — dark forest
        new ColorRGBA(0.30f, 0.20f, 0.08f, 0.90f), // paddock — earthy brown
        new ColorRGBA(0.55f, 0.22f, 0.04f, 0.90f), // fireplace — warm ember
        new ColorRGBA(0.10f, 0.35f, 0.45f, 0.90f), // fisher hut — ocean blue-green
    };

    private final AssetManager assetManager;
    private final Node guiNode;
    private final Camera cam;
    private final ScoreSystem score;
    private final ResourceSystem resources;
    private final Consumer<ToolMode> toolSetter;
    private final Runnable onClose;

    private Node panel;
    private boolean open = false;

    // Screen-space bounds of each card [x, y, w, h] in JME screen coords (y=0 at bottom)
    private final float[][] cardBounds = new float[TYPES.length][4];

    // Card background materials (for hover/active highlighting)
    private final Material[] cardMats = new Material[TYPES.length];
    private final Material[] cardBorderMats = new Material[TYPES.length];

    public BuildMenu(AssetManager assetManager, Node guiNode, Camera cam,
                     ScoreSystem score, ResourceSystem resources,
                     Consumer<ToolMode> toolSetter, Runnable onClose) {
        this.assetManager = assetManager;
        this.guiNode = guiNode;
        this.cam = cam;
        this.score = score;
        this.resources = resources;
        this.toolSetter = toolSetter;
        this.onClose = onClose;
        buildPanel();
    }

    // ── Public API ────────────────────────────────────────────────────────────

    public boolean isOpen() { return open; }

    public void open() {
        open = true;
        panel.setCullHint(Spatial.CullHint.Dynamic);
        rebuildCards(); // refresh affordability colours
    }

    public void close() {
        open = false;
        panel.setCullHint(Spatial.CullHint.Always);
    }

    public void toggle() {
        if (open) close(); else open();
    }

    /**
     * Call on left-click while menu is open.
     * Returns true if the click was consumed (hit a card or the panel background).
     */
    public boolean onClick(Vector2f cursor) {
        if (!open) return false;

        // Check each building card
        for (int i = 0; i < TYPES.length; i++) {
            float[] b = cardBounds[i];
            if (cursor.x >= b[0] && cursor.x <= b[0] + b[2]
                    && cursor.y >= b[1] && cursor.y <= b[1] + b[3]) {
                selectBuilding(TYPES[i]);
                return true;
            }
        }

        // Click anywhere on panel still consumes event (don't fall through to terrain)
        float px = panelX(), py = panelY();
        float ph = HEADER_H + TYPES.length * (CARD_H + CARD_GAP) + PADDING;
        if (cursor.x >= px && cursor.x <= px + PANEL_W
                && cursor.y >= py && cursor.y <= py + ph) {
            return true;
        }

        // Click outside — close menu
        close();
        return false;
    }

    /** Highlight card under cursor each frame (affordability tint). */
    public void update(Vector2f cursor) {
        if (!open) return;
        for (int i = 0; i < TYPES.length; i++) {
            float[] b = cardBounds[i];
            boolean hover = cursor.x >= b[0] && cursor.x <= b[0] + b[2]
                         && cursor.y >= b[1] && cursor.y <= b[1] + b[3];
            boolean canAfford = score.getScore() >= TYPES[i].scoreCost
                    && resources.canAfford(TYPES[i].woodCost, TYPES[i].stoneCost, 0);
            ColorRGBA base = CARD_COLORS[i];
            if (!canAfford) {
                cardMats[i].setColor("Color", new ColorRGBA(0.15f, 0.10f, 0.10f, 0.88f));
            } else if (hover) {
                cardMats[i].setColor("Color", brighten(base, 1.35f));
            } else {
                cardMats[i].setColor("Color", base);
            }
        }
    }

    // ── Panel construction ────────────────────────────────────────────────────

    private void buildPanel() {
        BitmapFont font = assetManager.loadFont("Interface/Fonts/Default.fnt");

        float px = panelX();
        float py = panelY();
        float ph = HEADER_H + TYPES.length * (CARD_H + CARD_GAP) + PADDING;

        panel = new Node("buildMenu");

        // ── Outer border ──
        addQuad(panel, "border",
                px - 3f, py - 3f, PANEL_W + 6f, ph + 6f, 0f,
                new ColorRGBA(0.55f, 0.42f, 0.12f, 0.95f)); // gold border

        // ── Panel background ──
        addQuad(panel, "bg",
                px, py, PANEL_W, ph, 1f,
                new ColorRGBA(0.06f, 0.05f, 0.12f, 0.95f)); // deep indigo

        // ── Header bar ──
        addQuad(panel, "header",
                px, py + ph - HEADER_H, PANEL_W, HEADER_H, 2f,
                new ColorRGBA(0.44f, 0.30f, 0.08f, 0.98f)); // amber header

        // Header title
        BitmapText title = bitmapText(font, "  Build",
                px + PADDING, py + ph - 6f, 2f,
                new ColorRGBA(1f, 0.95f, 0.78f, 1f), 1.15f);
        panel.attachChild(title);

        // ── Building cards ──
        for (int i = 0; i < TYPES.length; i++) {
            BuildingType type = TYPES[i];
            float cardY = py + ph - HEADER_H - (i + 1) * (CARD_H + CARD_GAP) + CARD_GAP;
            buildCard(panel, font, type, i, px, cardY);
            cardBounds[i] = new float[]{px + PADDING * 0.5f, cardY, PANEL_W - PADDING, CARD_H};
        }

        panel.setCullHint(Spatial.CullHint.Always);
        guiNode.attachChild(panel);
    }

    private void buildCard(Node parent, BitmapFont font, BuildingType type, int idx,
                           float px, float cardY) {
        float cx = px + PADDING * 0.5f;
        float cw = PANEL_W - PADDING;

        // Card border (slightly larger, brighter)
        Material borderMat = mat(brighten(CARD_COLORS[idx], 0.75f));
        cardBorderMats[idx] = borderMat;
        Geometry border = quad("cardBorder_" + idx, cx - 2f, cardY - 2f, cw + 4f, CARD_H + 4f, 2f);
        border.setMaterial(borderMat);
        parent.attachChild(border);

        // Card background
        Material bgMat = mat(CARD_COLORS[idx]);
        cardMats[idx] = bgMat;
        Geometry bg = quad("card_" + idx, cx, cardY, cw, CARD_H, 3f);
        bg.setMaterial(bgMat);
        parent.attachChild(bg);

        // Colour swatch (left strip)
        Geometry swatch = quad("swatch_" + idx, cx + 4f, cardY + 6f, 10f, CARD_H - 12f, 4f);
        swatch.setMaterial(mat(brighten(CARD_COLORS[idx], 1.7f)));
        parent.attachChild(swatch);

        // Building name
        BitmapText nameText = bitmapText(font, type.label,
                cx + 22f, cardY + CARD_H - 8f, 4f,
                new ColorRGBA(1f, 0.95f, 0.80f, 1f), 0.98f);
        parent.attachChild(nameText);

        // Score cost
        String costStr = type.scoreCost + " \u2605"; // ★
        BitmapText costText = bitmapText(font, costStr,
                cx + cw - 80f, cardY + CARD_H - 8f, 4f,
                new ColorRGBA(1.0f, 0.85f, 0.15f, 1f), 0.95f);
        parent.attachChild(costText);

        // Wood + stone cost
        String matStr = type.woodCost + " \u25a0 " + type.stoneCost + " \u25c6"; // ■ wood  ◆ stone
        BitmapText matText = bitmapText(font, matStr,
                cx + cw - 100f, cardY + CARD_H - 28f, 4f,
                new ColorRGBA(0.70f, 0.90f, 0.55f, 1f), 0.78f);
        parent.attachChild(matText);

        // Description (two lines, smaller)
        String[] lines = type.description.split("\n");
        for (int li = 0; li < lines.length; li++) {
            BitmapText desc = bitmapText(font, lines[li],
                    cx + 22f, cardY + CARD_H - 28f - li * 16f, 4f,
                    new ColorRGBA(0.78f, 0.78f, 0.78f, 1f), 0.74f);
            parent.attachChild(desc);
        }
    }

    private void rebuildCards() {
        // Just force affordability colour update — colours set in update()
    }

    private void selectBuilding(BuildingType type) {
        close();
        ToolMode mode = switch (type) {
            case HOUSE               -> ToolMode.BUILD_HOUSE;
            case FARM                -> ToolMode.BUILD_FARM;
            case STONECUTTER_HUT     -> ToolMode.BUILD_STONECUTTER;
            case CARPENTER_WORKSHOP  -> ToolMode.BUILD_CARPENTER;
            case HUNTER_HUT          -> ToolMode.BUILD_HUNTER_HUT;
            case PADDOCK             -> ToolMode.BUILD_PADDOCK;
            case FIREPLACE           -> ToolMode.BUILD_FIREPLACE;
            case FISHER_HUT          -> ToolMode.BUILD_FISHER_HUT;
        };
        toolSetter.accept(mode);
    }

    // ── Layout helpers ────────────────────────────────────────────────────────

    private float panelX() {
        return (cam.getWidth() - PANEL_W) / 2f;
    }

    private float panelY() {
        // Just above the bottom toolbar (toolbar is ~64px + 10px margin)
        return 80f;
    }

    // ── JME helpers ───────────────────────────────────────────────────────────

    private void addQuad(Node parent, String name,
                         float x, float y, float w, float h, float z,
                         ColorRGBA color) {
        Geometry g = quad(name, x, y, w, h, z);
        g.setMaterial(mat(color));
        parent.attachChild(g);
    }

    private Geometry quad(String name, float x, float y, float w, float h, float z) {
        Geometry g = new Geometry(name, new Quad(w, h));
        g.setLocalTranslation(x, y, z);
        g.setQueueBucket(RenderQueue.Bucket.Gui);
        return g;
    }

    private Material mat(ColorRGBA color) {
        Material m = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        m.setColor("Color", color.clone());
        m.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
        return m;
    }

    private BitmapText bitmapText(BitmapFont font, String text,
                                  float x, float y, float z,
                                  ColorRGBA color, float sizeMult) {
        BitmapText t = new BitmapText(font, false);
        t.setSize(font.getCharSet().getRenderedSize() * sizeMult);
        t.setColor(color);
        t.setText(text);
        t.setLocalTranslation(x, y, z);
        t.setQueueBucket(RenderQueue.Bucket.Gui);
        return t;
    }

    private static ColorRGBA brighten(ColorRGBA c, float f) {
        return new ColorRGBA(
            Math.min(1f, c.r * f),
            Math.min(1f, c.g * f),
            Math.min(1f, c.b * f),
            c.a);
    }
}
