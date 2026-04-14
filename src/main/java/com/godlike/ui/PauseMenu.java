package com.godlike.ui;

import com.jme3.asset.AssetManager;
import com.jme3.font.BitmapFont;
import com.jme3.font.BitmapText;
import com.jme3.material.Material;
import com.jme3.material.RenderState;
import com.jme3.math.ColorRGBA;
import com.jme3.math.Vector2f;
import com.jme3.scene.Geometry;
import com.jme3.scene.Node;
import com.jme3.scene.shape.Quad;

/**
 * Semi-transparent pause overlay rendered in guiNode.
 * Buttons: Resume, Save Game, Load Game, Quit.
 * Buttons are checked against cursor position on each click.
 */
public class PauseMenu {

    private final Node guiNode;
    private final Node menuRoot;
    private final AssetManager assetManager;

    private final int screenW, screenH;

    // Button hit-boxes [x, y, w, h] in screen pixels (y from bottom)
    private float resumeX, resumeY, resumeW, resumeH;
    private float saveX,   saveY,   saveW,   saveH;
    private float loadX,   loadY,   loadW,   loadH;
    private float quitX,   quitY,   quitW,   quitH;

    private Runnable onResume;
    private Runnable onSave;
    private Runnable onLoad;
    private Runnable onQuit;

    private boolean visible = false;

    private BitmapText statusText;

    public PauseMenu(AssetManager assetManager, Node guiNode, int screenW, int screenH) {
        this.assetManager = assetManager;
        this.guiNode = guiNode;
        this.screenW = screenW;
        this.screenH = screenH;
        this.menuRoot = new Node("pauseMenu");
        build();
    }

    public void setCallbacks(Runnable onResume, Runnable onSave, Runnable onLoad, Runnable onQuit) {
        this.onResume = onResume;
        this.onSave   = onSave;
        this.onLoad   = onLoad;
        this.onQuit   = onQuit;
    }

    public void show() {
        if (!visible) {
            guiNode.attachChild(menuRoot);
            visible = true;
        }
    }

    public void hide() {
        if (visible) {
            menuRoot.removeFromParent();
            visible = false;
        }
    }

    public boolean isVisible() { return visible; }

    /** Set a small status message shown at the bottom of the panel (e.g. "Saved!" or "No save found"). */
    public void setStatus(String msg) {
        if (statusText != null) {
            statusText.setText(msg);
            float w = statusText.getLineWidth();
            float panelX = (screenW - 340f) / 2f;
            statusText.setLocalTranslation(panelX + (340f - w) / 2f,
                    (screenH - 320f) / 2f + 18f, 2f);
        }
    }

    /**
     * Call from the game's left-click handler when the menu is visible.
     * Returns true to consume the click.
     */
    public boolean onClick(Vector2f cursor) {
        if (!visible) return false;
        if (hits(cursor, resumeX, resumeY, resumeW, resumeH)) {
            if (onResume != null) onResume.run();
            return true;
        }
        if (hits(cursor, saveX, saveY, saveW, saveH)) {
            if (onSave != null) onSave.run();
            return true;
        }
        if (hits(cursor, loadX, loadY, loadW, loadH)) {
            if (onLoad != null) onLoad.run();
            return true;
        }
        if (hits(cursor, quitX, quitY, quitW, quitH)) {
            if (onQuit != null) onQuit.run();
            return true;
        }
        return true; // swallow clicks even outside buttons
    }

    // ── Build ─────────────────────────────────────────────────────────────────

    private void build() {
        BitmapFont font = assetManager.loadFont("Interface/Fonts/Default.fnt");

        // Full-screen dim overlay
        addQuad("dim", 0, 0, screenW, screenH,
                new ColorRGBA(0f, 0f, 0f, 0.55f), 0);

        // Panel
        float panelW = 340f, panelH = 320f;
        float panelX = (screenW - panelW) / 2f;
        float panelY = (screenH - panelH) / 2f;

        // Border behind panel
        addQuad("border", panelX - 2, panelY - 2, panelW + 4, panelH + 4,
                new ColorRGBA(0.55f, 0.75f, 0.55f, 0.9f), 0.5f);
        addQuad("panel", panelX, panelY, panelW, panelH,
                new ColorRGBA(0.08f, 0.08f, 0.12f, 0.92f), 1);

        // Title
        BitmapText title = text(font, "PAUSED", 28f, ColorRGBA.White);
        float titleW = title.getLineWidth();
        title.setLocalTranslation((screenW - titleW) / 2f, panelY + panelH - 22f, 2f);
        menuRoot.attachChild(title);

        // Subtitle
        BitmapText sub = text(font, "The gods rest...", 14f,
                new ColorRGBA(0.7f, 0.85f, 0.7f, 1f));
        float subW = sub.getLineWidth();
        sub.setLocalTranslation((screenW - subW) / 2f, panelY + panelH - 52f, 2f);
        menuRoot.attachChild(sub);

        // Four buttons, evenly spaced
        float btnW = 220f, btnH = 44f;
        float btnX = (screenW - btnW) / 2f;
        // Spacing from bottom of panel: 14 + (btnH + 14) * index
        float gap = 14f;

        quitY   = panelY + gap;
        loadY   = quitY + btnH + gap;
        saveY   = loadY + btnH + gap;
        resumeY = saveY + btnH + gap;

        resumeX = btnX; resumeW = btnW; resumeH = btnH;
        saveX   = btnX; saveW   = btnW; saveH   = btnH;
        loadX   = btnX; loadW   = btnW; loadH   = btnH;
        quitX   = btnX; quitW   = btnW; quitH   = btnH;

        addButton("Resume  [ESC]", resumeX, resumeY, resumeW, resumeH,
                new ColorRGBA(0.18f, 0.52f, 0.22f, 0.95f), font);
        addButton("Save Game", saveX, saveY, saveW, saveH,
                new ColorRGBA(0.20f, 0.38f, 0.60f, 0.95f), font);
        addButton("Load Game", loadX, loadY, loadW, loadH,
                new ColorRGBA(0.28f, 0.28f, 0.48f, 0.95f), font);
        addButton("Quit Game", quitX, quitY, quitW, quitH,
                new ColorRGBA(0.52f, 0.14f, 0.12f, 0.95f), font);

        // Status label (empty by default)
        statusText = text(font, "", 12f, new ColorRGBA(0.8f, 0.9f, 0.8f, 1f));
        statusText.setLocalTranslation(panelX, panelY + 18f, 2f);
        menuRoot.attachChild(statusText);
    }

    private void addButton(String label, float x, float y, float w, float h,
                           ColorRGBA color, BitmapFont font) {
        addQuad("btnborder_" + label, x - 1, y - 1, w + 2, h + 2,
                new ColorRGBA(1f, 1f, 1f, 0.25f), 1.5f);
        addQuad("btn_" + label, x, y, w, h, color, 2);

        BitmapText t = text(font, label, 16f, ColorRGBA.White);
        float tw = t.getLineWidth();
        float th = t.getHeight();
        t.setLocalTranslation(x + (w - tw) / 2f, y + (h + th) / 2f, 3f);
        menuRoot.attachChild(t);
    }

    private void addQuad(String name, float x, float y, float w, float h,
                         ColorRGBA color, float z) {
        Geometry geo = new Geometry(name, new Quad(w, h));
        Material mat = new Material(assetManager, "Common/MatDefs/Misc/Unshaded.j3md");
        mat.setColor("Color", color);
        mat.getAdditionalRenderState().setBlendMode(RenderState.BlendMode.Alpha);
        geo.setMaterial(mat);
        geo.setLocalTranslation(x, y, z);
        menuRoot.attachChild(geo);
    }

    private BitmapText text(BitmapFont font, String str, float size, ColorRGBA color) {
        BitmapText t = new BitmapText(font, false);
        t.setSize(size);
        t.setColor(color);
        t.setText(str);
        return t;
    }

    private boolean hits(Vector2f cursor, float x, float y, float w, float h) {
        return cursor.x >= x && cursor.x <= x + w
            && cursor.y >= y && cursor.y <= y + h;
    }
}
