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
 * Mouse wheel scrolls when too many buildings to fit on screen.
 */
public class BuildMenu {

    // Card dimensions
    private static final float PANEL_W   = 420f;
    private static final float CARD_H    = 76f;
    private static final float CARD_GAP  = 6f;
    private static final float HEADER_H  = 42f;
    private static final float PADDING   = 12f;

    /** Pixels scrolled per scroll-wheel notch. */
    private static final float SCROLL_STEP = CARD_H + CARD_GAP;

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

    // Per-card nodes — each card's geometries are children of cardNodes[i]
    // so we can cull them and translate them together.
    private final Node[]     cardNodes    = new Node[TYPES.length];
    private final Material[] cardMats     = new Material[TYPES.length];
    private final Material[] cardBorderMats = new Material[TYPES.length];

    // Scroll state
    private float scrollOffset = 0f;   // pixels scrolled (0 = top)
    private float maxScroll    = 0f;   // maximum scrollOffset value
    private float panelVisibleH;       // actual rendered panel height
    private float cardsViewH;          // visible height of cards area (below header)

    // Base card Y positions (screen-space, scroll=0). cardNodes[i] is shifted by scrollOffset.
    private final float[] baseCardY = new float[TYPES.length];

    // Scroll indicator text
    private BitmapText scrollHintText;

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
        scrollOffset = 0f;
        updateCardsTranslation();
        updateCardVisibility();
        panel.setCullHint(Spatial.CullHint.Dynamic);
    }

    public void close() {
        open = false;
        panel.setCullHint(Spatial.CullHint.Always);
    }

    public void toggle() {
        if (open) close(); else open();
    }

    /**
     * Called from CameraController when the menu is open and the scroll wheel turns.
     * delta > 0 = scroll down (reveal later cards); delta < 0 = scroll up.
     */
    public void onScroll(float delta) {
        scrollOffset = Math.max(0f, Math.min(maxScroll, scrollOffset + delta * SCROLL_STEP));
        updateCardsTranslation();
        updateCardVisibility();
        updateScrollHint();
    }

    /**
     * Call on left-click while menu is open.
     * Returns true if the click was consumed (hit a card or the panel background).
     */
    public boolean onClick(Vector2f cursor) {
        if (!open) return false;

        float py = panelY();

        // Check each visible card (account for scroll)
        for (int i = 0; i < TYPES.length; i++) {
            if (cardNodes[i].getCullHint() == Spatial.CullHint.Always) continue;
            float cx = panelX() + PADDING * 0.5f;
            float cw = PANEL_W - PADDING;
            float cy = baseCardY[i] + scrollOffset;
            if (cursor.x >= cx && cursor.x <= cx + cw
                    && cursor.y >= cy && cursor.y <= cy + CARD_H) {
                selectBuilding(TYPES[i]);
                return true;
            }
        }

        // Click anywhere on panel still consumes event
        float px = panelX();
        if (cursor.x >= px && cursor.x <= px + PANEL_W
                && cursor.y >= py && cursor.y <= py + panelVisibleH) {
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
            if (cardNodes[i].getCullHint() == Spatial.CullHint.Always) continue;
            float cx = panelX() + PADDING * 0.5f;
            float cw = PANEL_W - PADDING;
            float cy = baseCardY[i] + scrollOffset;
            boolean hover = cursor.x >= cx && cursor.x <= cx + cw
                         && cursor.y >= cy && cursor.y <= cy + CARD_H;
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

        // Total height if all cards were visible at once
        float fullH = HEADER_H + TYPES.length * (CARD_H + CARD_GAP) + PADDING;

        // Limit panel to available screen space (leave room above toolbar + some top margin)
        float availH = cam.getHeight() - py - 50f;
        panelVisibleH = Math.min(fullH, availH);
        cardsViewH    = panelVisibleH - HEADER_H - PADDING;
        maxScroll     = Math.max(0f, TYPES.length * (CARD_H + CARD_GAP) - cardsViewH);

        panel = new Node("buildMenu");

        // ── Outer border ──
        addQuad(panel, "border",
                px - 3f, py - 3f, PANEL_W + 6f, panelVisibleH + 6f, 0f,
                new ColorRGBA(0.55f, 0.42f, 0.12f, 0.95f));

        // ── Panel background ──
        addQuad(panel, "bg",
                px, py, PANEL_W, panelVisibleH, 1f,
                new ColorRGBA(0.06f, 0.05f, 0.12f, 0.95f));

        // ── Header bar (at top of panel) ──
        addQuad(panel, "header",
                px, py + panelVisibleH - HEADER_H, PANEL_W, HEADER_H, 2f,
                new ColorRGBA(0.44f, 0.30f, 0.08f, 0.98f));

        // Header title
        String titleStr = maxScroll > 0f ? "  Build  (scroll \u25bc\u25b2)" : "  Build";
        BitmapText title = bitmapText(font, titleStr,
                px + PADDING, py + panelVisibleH - 6f, 2f,
                new ColorRGBA(1f, 0.95f, 0.78f, 1f), 1.15f);
        panel.attachChild(title);

        // ── Thin top/bottom mask strips to hide cards peeking under the chrome ──
        // Bottom strip (covers below cards viewport)
        addQuad(panel, "maskBottom",
                px, py, PANEL_W, PADDING, 8f,
                new ColorRGBA(0.06f, 0.05f, 0.12f, 0.98f));
        // Top strip (covers above cards viewport, just under header)
        addQuad(panel, "maskTop",
                px, py + panelVisibleH - HEADER_H - 2f, PANEL_W, 4f, 8f,
                new ColorRGBA(0.06f, 0.05f, 0.12f, 0.98f));

        // ── Scroll hint (bottom right) ──
        scrollHintText = bitmapText(font, "",
                px + PANEL_W - 85f, py + 10f, 9f,
                new ColorRGBA(0.70f, 0.70f, 0.70f, 0.80f), 0.72f);
        panel.attachChild(scrollHintText);

        // ── Building cards ──
        // baseCardY[i] = bottom edge of card i when scrollOffset = 0
        // Cards are stacked top-to-bottom: card 0 at highest Y, card N-1 at lowest Y
        for (int i = 0; i < TYPES.length; i++) {
            // Bottom edge Y of card i (scroll=0): just below header, stepping downward
            float cardY = py + panelVisibleH - HEADER_H - (i + 1) * (CARD_H + CARD_GAP) + CARD_GAP;
            baseCardY[i] = cardY;

            Node cardNode = new Node("cardNode_" + i);
            cardNodes[i] = cardNode;
            buildCard(cardNode, font, TYPES[i], i, panelX(), cardY);
            panel.attachChild(cardNode);
        }

        updateCardVisibility();
        updateScrollHint();

        panel.setCullHint(Spatial.CullHint.Always);
        guiNode.attachChild(panel);
    }

    private void buildCard(Node parent, BitmapFont font, BuildingType type, int idx,
                           float px, float cardY) {
        float cx = px + PADDING * 0.5f;
        float cw = PANEL_W - PADDING;

        // Card border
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
        String costStr = type.scoreCost + " \u2605";
        BitmapText costText = bitmapText(font, costStr,
                cx + cw - 80f, cardY + CARD_H - 8f, 4f,
                new ColorRGBA(1.0f, 0.85f, 0.15f, 1f), 0.95f);
        parent.attachChild(costText);

        // Wood + stone cost
        String matStr = type.woodCost + " \u25a0 " + type.stoneCost + " \u25c6";
        BitmapText matText = bitmapText(font, matStr,
                cx + cw - 100f, cardY + CARD_H - 28f, 4f,
                new ColorRGBA(0.70f, 0.90f, 0.55f, 1f), 0.78f);
        parent.attachChild(matText);

        // Description
        String[] lines = type.description.split("\n");
        for (int li = 0; li < lines.length; li++) {
            BitmapText desc = bitmapText(font, lines[li],
                    cx + 22f, cardY + CARD_H - 28f - li * 16f, 4f,
                    new ColorRGBA(0.78f, 0.78f, 0.78f, 1f), 0.74f);
            parent.attachChild(desc);
        }
    }

    /** Move all card nodes by the current scrollOffset. */
    private void updateCardsTranslation() {
        for (Node cardNode : cardNodes) {
            cardNode.setLocalTranslation(0f, scrollOffset, 0f);
        }
    }

    /** Cull cards whose center lies outside the visible cards viewport. */
    private void updateCardVisibility() {
        float py = panelY();
        float viewBottom = py + PADDING;
        float viewTop    = py + panelVisibleH - HEADER_H;

        for (int i = 0; i < TYPES.length; i++) {
            float cardCenter = baseCardY[i] + scrollOffset + CARD_H * 0.5f;
            boolean visible = cardCenter >= viewBottom && cardCenter <= viewTop;
            cardNodes[i].setCullHint(visible ? Spatial.CullHint.Dynamic : Spatial.CullHint.Always);
        }
    }

    private void updateScrollHint() {
        if (maxScroll <= 0f) {
            scrollHintText.setText("");
            return;
        }
        boolean canUp   = scrollOffset > 0f;
        boolean canDown = scrollOffset < maxScroll;
        String hint = (canUp ? "\u25b2 " : "  ") + (canDown ? "\u25bc" : "");
        scrollHintText.setText(hint);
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
