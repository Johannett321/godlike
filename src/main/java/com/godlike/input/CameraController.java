package com.godlike.input;

import com.jme3.input.InputManager;
import com.jme3.input.KeyInput;
import com.jme3.input.MouseInput;
import com.jme3.input.controls.*;
import com.jme3.math.FastMath;
import com.jme3.math.Vector3f;
import com.jme3.renderer.Camera;

/**
 * Orbit camera: always looks at a pivot point above the terrain.
 *
 *   WASD           — pan pivot
 *   Right-drag     — orbit (rotate) around pivot
 *   Scroll wheel   — zoom in/out
 */
public class CameraController implements ActionListener, AnalogListener {

    private static final float PAN_SPEED    = 20f;
    private static final float ORBIT_SPEED  = 2.5f;
    private static final float MIN_ZOOM     = 8f;
    private static final float MAX_ZOOM     = 100f;
    /** How many units the target distance changes per scroll tick. */
    private static final float ZOOM_STEP    = 5f;
    /** Fraction of (target - current) closed per second — controls smoothness. */
    private static final float ZOOM_SMOOTH  = 8f;

    private final Camera cam;
    private final InputManager input;

    /** Returns terrain world-Y at a given (worldX, worldZ). Set from Main after terrain is built. */
    private java.util.function.BiFunction<Float, Float, Float> terrainHeightFn;
    /** Minimum gap between camera position and terrain surface. */
    private static final float MIN_TERRAIN_CLEARANCE = 3f;

    /**
     * Returns the world-space terrain point currently under the mouse cursor,
     * or null if the cursor isn't over terrain. Set from Main after terrain is built.
     */
    private java.util.function.Supplier<Vector3f> cursorTerrainHitFn;

    public void setTerrainHeightFn(java.util.function.BiFunction<Float, Float, Float> fn) {
        this.terrainHeightFn = fn;
    }

    public void setCursorTerrainHitFn(java.util.function.Supplier<Vector3f> fn) {
        this.cursorTerrainHitFn = fn;
    }

    /**
     * When {@code interceptor} returns true, scroll-wheel events are forwarded to
     * {@code onScroll} (positive = scroll down / reveal later items, negative = scroll up)
     * instead of zooming the camera.
     */
    public void setScrollInterceptor(java.util.function.Supplier<Boolean> interceptor,
                                     java.util.function.Consumer<Float> onScroll) {
        this.scrollInterceptor = interceptor;
        this.onScroll = onScroll;
    }

    private java.util.function.Supplier<Boolean> scrollInterceptor = () -> false;
    private java.util.function.Consumer<Float>   onScroll          = delta -> {};

    // Orbit state
    private Vector3f pivot       = new Vector3f(0, 0, 0);
    private float    distance    = 50f;
    private float    zoomTarget  = 50f;      // what distance is lerping toward
    private float    yaw         = 0f;       // horizontal rotation (radians)
    private float    pitch       = FastMath.PI / 4f; // vertical angle (~45°)

    /** Fraction of pan velocity shed per second (higher = snappier stop). */
    private static final float PAN_FRICTION = 10f;

    // Input flags
    private boolean left, right, forward, back;
    private boolean rightDragging  = false;
    private boolean middleDragging = false;

    // Pan velocity (world units/s) — smoothly accelerates and decelerates
    private final Vector3f panVelocity = new Vector3f();

    public CameraController(Camera cam, InputManager input) {
        this.cam = cam;
        this.input = input;
        registerMappings();
        applyCamera();
    }

    // ── Registration ──────────────────────────────────────────────────────────

    private void registerMappings() {
        input.addMapping("CamLeft",    new KeyTrigger(KeyInput.KEY_A));
        input.addMapping("CamRight",   new KeyTrigger(KeyInput.KEY_D));
        input.addMapping("CamForward", new KeyTrigger(KeyInput.KEY_W));
        input.addMapping("CamBack",    new KeyTrigger(KeyInput.KEY_S));
        input.addMapping("ZoomIn",     new MouseAxisTrigger(MouseInput.AXIS_WHEEL, false));
        input.addMapping("ZoomOut",    new MouseAxisTrigger(MouseInput.AXIS_WHEEL, true));
        input.addMapping("RightDrag",  new MouseButtonTrigger(MouseInput.BUTTON_RIGHT));
        input.addMapping("MiddleDrag", new MouseButtonTrigger(MouseInput.BUTTON_MIDDLE));
        input.addMapping("OrbitX",     new MouseAxisTrigger(MouseInput.AXIS_X, false));
        input.addMapping("OrbitXNeg",  new MouseAxisTrigger(MouseInput.AXIS_X, true));
        input.addMapping("OrbitY",     new MouseAxisTrigger(MouseInput.AXIS_Y, false));
        input.addMapping("OrbitYNeg",  new MouseAxisTrigger(MouseInput.AXIS_Y, true));

        input.addListener(this,
            "CamLeft", "CamRight", "CamForward", "CamBack",
            "ZoomIn", "ZoomOut",
            "RightDrag", "MiddleDrag",
            "OrbitX", "OrbitXNeg", "OrbitY", "OrbitYNeg");
    }

    public void cleanup() {
        input.deleteMapping("CamLeft");
        input.deleteMapping("CamRight");
        input.deleteMapping("CamForward");
        input.deleteMapping("CamBack");
        input.deleteMapping("ZoomIn");
        input.deleteMapping("ZoomOut");
        input.deleteMapping("RightDrag");
        input.deleteMapping("MiddleDrag");
        input.deleteMapping("OrbitX");
        input.deleteMapping("OrbitXNeg");
        input.deleteMapping("OrbitY");
        input.deleteMapping("OrbitYNeg");
    }

    // ── ActionListener ────────────────────────────────────────────────────────

    @Override
    public void onAction(String name, boolean isPressed, float tpf) {
        switch (name) {
            case "CamLeft"    -> left    = isPressed;
            case "CamRight"   -> right   = isPressed;
            case "CamForward" -> forward = isPressed;
            case "CamBack"    -> back    = isPressed;
            case "RightDrag"  -> {
                rightDragging = isPressed;
                if (isPressed) rePivotToCursor();
            }
            case "MiddleDrag" -> middleDragging = isPressed;
        }
    }

    // ── AnalogListener ────────────────────────────────────────────────────────

    @Override
    public void onAnalog(String name, float value, float tpf) {
        switch (name) {
            case "ZoomIn"  -> { if (scrollInterceptor.get()) onScroll.accept(-1f);
                               else zoomTarget = FastMath.clamp(zoomTarget - ZOOM_STEP, MIN_ZOOM, MAX_ZOOM); }
            case "ZoomOut" -> { if (scrollInterceptor.get()) onScroll.accept( 1f);
                               else zoomTarget = FastMath.clamp(zoomTarget + ZOOM_STEP, MIN_ZOOM, MAX_ZOOM); }
            case "OrbitX"    -> {
                if (rightDragging)  yaw -= value * ORBIT_SPEED;
                if (middleDragging) pivot.subtractLocal(panRight(value * distance * 1.5f));
            }
            case "OrbitXNeg" -> {
                if (rightDragging)  yaw += value * ORBIT_SPEED;
                if (middleDragging) pivot.addLocal(panRight(value * distance * 1.5f));
            }
            case "OrbitY"    -> {
                if (rightDragging)  pitch = clampPitch(pitch - value * ORBIT_SPEED);
                if (middleDragging) pivot.subtractLocal(panForward(value * distance * 1.5f));
            }
            case "OrbitYNeg" -> {
                if (rightDragging)  pitch = clampPitch(pitch + value * ORBIT_SPEED);
                if (middleDragging) pivot.addLocal(panForward(value * distance * 1.5f));
            }
        }
    }

    // ── Update ────────────────────────────────────────────────────────────────

    public void update(float tpf) {
        // Smooth zoom: lerp distance toward target
        distance += (zoomTarget - distance) * Math.min(1f, ZOOM_SMOOTH * tpf);

        // Pan speed scales with zoom so movement feels consistent at all zoom levels
        float speed = PAN_SPEED * (distance / 50f);

        Vector3f forward3 = new Vector3f(FastMath.sin(yaw), 0, FastMath.cos(yaw));
        Vector3f right3   = new Vector3f(FastMath.cos(yaw), 0, -FastMath.sin(yaw));

        // Accumulate desired velocity from held keys
        Vector3f desired = new Vector3f();
        if (forward) desired.subtractLocal(forward3);
        if (back)    desired.addLocal(forward3);
        if (left)    desired.subtractLocal(right3);
        if (right)   desired.addLocal(right3);

        boolean anyKey = forward || back || left || right;
        if (anyKey) {
            if (desired.lengthSquared() > 0) desired.normalizeLocal();
            desired.multLocal(speed);
            // Lerp velocity toward desired (acceleration)
            panVelocity.interpolateLocal(desired, Math.min(1f, PAN_FRICTION * tpf));
        } else {
            // No keys held — lerp to zero (deceleration / glide)
            panVelocity.interpolateLocal(Vector3f.ZERO, Math.min(1f, PAN_FRICTION * tpf));
        }

        pivot.addLocal(panVelocity.mult(tpf));

        applyCamera();
    }

    // ── Pivot re-centering ────────────────────────────────────────────────────

    /**
     * Moves the orbit pivot to the terrain point under the cursor (if any),
     * keeping the camera in exactly the same position by recomputing distance,
     * yaw, and pitch from the new pivot.
     */
    private void rePivotToCursor() {
        if (cursorTerrainHitFn == null) return;
        Vector3f hit = cursorTerrainHitFn.get();
        if (hit == null) return;

        // Camera stays put; recalculate orbit parameters around new pivot
        Vector3f camPos = cam.getLocation();
        Vector3f toPivot = camPos.subtract(hit); // pivot→cam direction from new pivot

        float newDist = toPivot.length();
        if (newDist < 0.01f) return;

        pivot.set(hit);
        distance   = newDist;
        zoomTarget = newDist;
        yaw        = FastMath.atan2(toPivot.x, toPivot.z);
        float horizLen = FastMath.sqrt(toPivot.x * toPivot.x + toPivot.z * toPivot.z);
        pitch      = clampPitch(FastMath.atan2(toPivot.y, horizLen));
    }

    // ── Camera positioning ────────────────────────────────────────────────────

    private void applyCamera() {
        float x = pivot.x + distance * FastMath.sin(yaw) * FastMath.cos(pitch);
        float y = pivot.y + distance * FastMath.sin(pitch);
        float z = pivot.z + distance * FastMath.cos(yaw) * FastMath.cos(pitch);

        // Clamp camera above terrain so it cannot clip into mountains
        if (terrainHeightFn != null) {
            float terrainY = terrainHeightFn.apply(x, z);
            float minY = terrainY + MIN_TERRAIN_CLEARANCE;
            if (y < minY) {
                y = minY;
                // Also push zoomTarget out so the next frame doesn't fight back in
                float newDist = (y - pivot.y) / FastMath.sin(pitch);
                if (newDist > distance) {
                    distance    = newDist;
                    zoomTarget  = Math.max(zoomTarget, newDist);
                }
            }
        }

        cam.setLocation(new Vector3f(x, y, z));
        cam.lookAt(pivot, Vector3f.UNIT_Y);
    }

    private float clampPitch(float p) {
        return FastMath.clamp(p, 0.25f, FastMath.HALF_PI - 0.05f);
    }

    /** World-space right vector for current yaw (no pitch). */
    private Vector3f panRight(float amount) {
        return new Vector3f(FastMath.cos(yaw) * amount, 0, -FastMath.sin(yaw) * amount);
    }

    /** World-space forward vector for current yaw (no pitch). */
    private Vector3f panForward(float amount) {
        return new Vector3f(-FastMath.sin(yaw) * amount, 0, -FastMath.cos(yaw) * amount);
    }

    public Vector3f getPivot() { return pivot; }
    public boolean isRightDragging() { return rightDragging; }
}
